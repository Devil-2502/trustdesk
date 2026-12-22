package com.trustdesk.api.jobs;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.trustdesk.api.answering.AnswerDraftService;
import com.trustdesk.api.answering.DraftHook;
import com.trustdesk.api.answering.VerifiedDraft;
import com.trustdesk.api.common.NotFoundException;
import com.trustdesk.api.demo.DemoLimitException;
import com.trustdesk.api.docservice.DraftUnavailableException;
import com.trustdesk.api.questionnaire.InvalidAnswerStateException;
import com.trustdesk.api.questionnaire.Question;
import com.trustdesk.api.security.AuthPrincipal;
import com.trustdesk.api.user.Membership;
import com.trustdesk.api.user.MembershipRepository;

/**
 * Worker chạy nền: lấy từng câu hỏi trong hàng đợi, soạn nháp, lưu, báo tiến độ.
 *
 * Mỗi câu đi qua ba transaction ngắn, không transaction nào giữ kết nối database trong lúc chờ LLM:
 *   1. nhận câu (FOR UPDATE SKIP LOCKED, đặt lease);
 *   2. soạn: đọc câu hỏi, gọi LLM ngoài transaction;
 *   3. lưu câu trả lời VÀ đánh dấu câu xong trong cùng một transaction, chỉ khi lease còn khớp.
 *
 * Container bị kill ở bất kỳ bước nào: hoặc câu chưa được lưu (lease hết hạn, câu quay lại hàng đợi, soạn lại),
 * hoặc đã lưu và đã đánh dấu xong cùng lúc. Không có trường hợp lưu rồi mà vẫn soạn lại, hay ghi hai lần.
 */
@Component
public class DraftJobWorker implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(DraftJobWorker.class);
    private static final Duration RECLAIM_EVERY = Duration.ofSeconds(5);

    private final DraftJobStore store;
    private final DraftJobService jobs;
    private final DraftJobEvents events;
    private final AnswerDraftService drafts;
    private final MembershipRepository memberships;
    private final TransactionTemplate transaction;

    private final boolean enabled;
    private final int workerCount;
    private final Duration pollInterval;
    private final Duration lease;
    private final int maxAttempts;
    private final Duration backoffBase;
    private final Duration backoffMax;

    private final List<Thread> threads = new ArrayList<>();
    private volatile boolean running;
    private volatile long lastReclaim;

    public DraftJobWorker(DraftJobStore store, DraftJobService jobs, DraftJobEvents events, AnswerDraftService drafts,
                          MembershipRepository memberships, PlatformTransactionManager transactionManager,
                          @Value("${trustdesk.jobs.enabled:true}") boolean enabled,
                          @Value("${trustdesk.jobs.workers:2}") int workerCount,
                          @Value("${trustdesk.jobs.poll-interval:PT1S}") Duration pollInterval,
                          @Value("${trustdesk.jobs.lease:PT2M}") Duration lease,
                          @Value("${trustdesk.jobs.max-attempts:5}") int maxAttempts,
                          @Value("${trustdesk.jobs.backoff-base:PT5S}") Duration backoffBase,
                          @Value("${trustdesk.jobs.backoff-max:PT2M}") Duration backoffMax) {
        this.store = store;
        this.jobs = jobs;
        this.events = events;
        this.drafts = drafts;
        this.memberships = memberships;
        this.transaction = new TransactionTemplate(transactionManager);
        this.enabled = enabled;
        this.workerCount = workerCount;
        this.pollInterval = pollInterval;
        this.lease = lease;
        this.maxAttempts = maxAttempts;
        this.backoffBase = backoffBase;
        this.backoffMax = backoffMax;
    }

    // ---- Vòng lặp -------------------------------------------------------------------------------------------

    @Override
    public void start() {
        if (!enabled || running) {
            return;
        }
        running = true;
        for (int i = 0; i < workerCount; i++) {
            Thread thread = new Thread(this::loop, "draft-worker-" + (i + 1));
            thread.setDaemon(true);
            threads.add(thread);
            thread.start();
        }
        log.info("Started {} draft job worker(s)", workerCount);
    }

    @Override
    public void stop() {
        running = false;
        threads.forEach(Thread::interrupt);
        for (Thread thread : threads) {
            try {
                thread.join(Duration.ofSeconds(5));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        threads.clear();
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private void loop() {
        while (running) {
            try {
                reclaimIfDue();
                if (!runOnce()) {
                    Thread.sleep(pollInterval);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException e) {
                // Mất kết nối database chẳng hạn: nghỉ một nhịp rồi thử tiếp, không để thread chết
                log.warn("Draft worker iteration failed: {}", e.toString());
                try {
                    Thread.sleep(pollInterval);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private void reclaimIfDue() {
        long now = System.nanoTime();
        if (now - lastReclaim >= RECLAIM_EVERY.toNanos()) {
            lastReclaim = now;
            Integer reclaimed = transaction.execute(status -> store.reclaimExpired());
            if (reclaimed != null && reclaimed > 0) {
                log.info("Requeued {} draft job item(s) whose worker stopped", reclaimed);
            }
        }
    }

    /**
     * Nhận và xử lý một câu. Test gọi trực tiếp thay cho thread nền để chạy tuần tự, dễ kiểm chứng.
     *
     * @return false nếu không còn câu nào đến lượt
     */
    public boolean runOnce() {
        Optional<ClaimedItem> claimed = transaction.execute(status -> store.claimNext(lease));
        if (claimed == null || claimed.isEmpty()) {
            return false;
        }
        process(claimed.get());
        return true;
    }

    /** Trả hết các câu có lease đã hết hạn về hàng đợi (test dùng sau khi giả lập worker chết). */
    public int reclaimExpired() {
        Integer count = transaction.execute(status -> store.reclaimExpired());
        return count == null ? 0 : count;
    }

    // ---- Một câu --------------------------------------------------------------------------------------------

    private void process(ClaimedItem item) {
        Optional<Membership> creator = memberships.findByUserIdAndTenantId(item.createdBy(), item.tenantId());
        if (creator.isEmpty()) {
            finish(item, DraftJobStore.ITEM_FAILED, null, "The person who started this job is no longer a member");
            return;
        }
        // Chạy với đúng tenant và người tạo job: tenant filter, quyền và audit giống như họ tự bấm
        AuthPrincipal principal = new AuthPrincipal(item.createdBy(), item.tenantId(), creator.get().getRole());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
            principal, null, List.of(new SimpleGrantedAuthority("ROLE_" + principal.role().name()))));
        try {
            drafts.generate(item.questionnaireId(), item.questionId(), new JobHook(item));
            publish(item);
        } catch (SkipQuestionException | InvalidAnswerStateException e) {
            finish(item, DraftJobStore.ITEM_SKIPPED, null, null);
        } catch (NotFoundException e) {
            // Câu hỏi vừa bị xoá (chọn lại cột): dòng của job đã mất theo, không còn gì để cập nhật
            publish(item);
        } catch (LeaseLostException e) {
            log.warn("{}: another worker took over, result discarded", e.getMessage());
        } catch (DemoLimitException e) {
            // Bản demo hết lượt gọi AI trong ngày: thử lại cũng vô ích
            finish(item, DraftJobStore.ITEM_FAILED, null, e.getMessage());
        } catch (DraftUnavailableException e) {
            if (e.isRetryable()) {
                retryOrFail(item, e.getMessage());
            } else {
                finish(item, DraftJobStore.ITEM_FAILED, null, e.getMessage());
            }
        } catch (RuntimeException e) {
            // Lỗi không lường trước (ví dụ xung đột khi có người sửa cùng câu): thử lại vài lần rồi bỏ
            log.warn("Draft job item {} failed: {}", item.id(), e.toString());
            retryOrFail(item, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private void retryOrFail(ClaimedItem item, String error) {
        if (item.attempts() >= maxAttempts) {
            finish(item, DraftJobStore.ITEM_FAILED, null, "Gave up after " + item.attempts() + " attempts: " + error);
            return;
        }
        Duration delay = backoff(item.attempts());
        transaction.executeWithoutResult(status -> {
            String jobStatus = store.lockJob(item.jobId()).orElse(DraftJobStore.JOB_CANCELLED);
            if (DraftJobStore.JOB_RUNNING.equals(jobStatus)) {
                store.retryLater(item, delay, error);
            } else {
                // Job đã bị dừng trong lúc chờ: không xếp lại hàng
                store.finishItem(item, DraftJobStore.ITEM_CANCELLED, null, error);
            }
        });
        publish(item);
    }

    /**
     * Exponential backoff có jitter: lần 1 chờ ~base, lần 2 ~2×base, lần 3 ~4×base..., tối đa backoffMax.
     * Jitter (50–100%) để nhiều worker bị 429 cùng lúc không cùng quay lại một lúc.
     */
    Duration backoff(int attempts) {
        long base = backoffBase.toMillis();
        if (base <= 0) {
            return Duration.ZERO;
        }
        long exponential = base << Math.min(attempts - 1, 20);
        long capped = Math.min(exponential, backoffMax.toMillis());
        long jittered = (long) (capped * (0.5 + ThreadLocalRandom.current().nextDouble() * 0.5));
        return Duration.ofMillis(jittered);
    }

    private void finish(ClaimedItem item, String status, String outcome, String error) {
        transaction.executeWithoutResult(tx -> {
            store.lockJob(item.jobId());
            if (store.finishItem(item, status, outcome, error)) {
                store.completeIfFinished(item.jobId());
            }
        });
        publish(item);
    }

    private void publish(ClaimedItem item) {
        try {
            events.publish(jobs.snapshot(item.tenantId(), item.jobId()));
        } catch (JobNotFoundException e) {
            // Bảng hỏi vừa bị xoá cùng job
        }
    }

    /** Gắn việc đánh dấu "xong" vào đúng transaction lưu câu trả lời. */
    private final class JobHook implements DraftHook {

        private final ClaimedItem item;

        JobHook(ClaimedItem item) {
            this.item = item;
        }

        @Override
        public void check(Question question) {
            // Job chỉ soạn câu còn trống: có người vừa trả lời tay thì giữ nguyên câu của họ
            if (question.getAnswer() != null && !question.getAnswer().isBlank()) {
                throw new SkipQuestionException("Question " + question.getId() + " was answered meanwhile");
            }
        }

        @Override
        public void afterSave(VerifiedDraft result) {
            store.lockJob(item.jobId());
            if (!store.finishItem(item, DraftJobStore.ITEM_DONE, outcome(result), null)) {
                throw new LeaseLostException(item.id());
            }
            store.completeIfFinished(item.jobId());
        }
    }

    private static String outcome(VerifiedDraft result) {
        if (result.model() == null) {
            return "NONE";
        }
        return AnswerDraftService.LIBRARY_MODEL.equals(result.model()) ? "LIBRARY" : "LLM";
    }
}
