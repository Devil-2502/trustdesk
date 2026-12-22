package com.trustdesk.api.jobs;

import java.util.Optional;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.trustdesk.api.questionnaire.QuestionnaireNotFoundException;
import com.trustdesk.api.questionnaire.QuestionnaireRepository;
import com.trustdesk.api.security.AuthPrincipal;
import com.trustdesk.api.team.Permissions;
import com.trustdesk.api.tenant.TenantContext;

/** Các thao tác của người dùng với job soạn nháp: tạo, xem, dừng, theo dõi tiến độ. */
@Service
public class DraftJobService {

    private final DraftJobStore store;
    private final DraftJobEvents events;
    private final QuestionnaireRepository questionnaires;
    private final Permissions permissions;
    private final TransactionTemplate transaction;

    public DraftJobService(DraftJobStore store, DraftJobEvents events, QuestionnaireRepository questionnaires,
                           Permissions permissions, PlatformTransactionManager transactionManager) {
        this.store = store;
        this.events = events;
        this.questionnaires = questionnaires;
        this.permissions = permissions;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /** @param created false nếu bảng hỏi đã có job đang chạy và job đó được trả lại */
    public record Started(JobSnapshot job, boolean created) {
    }

    /**
     * Tạo job soạn mọi câu chưa có câu trả lời. Idempotent: đang có job chạy thì trả lại job đó.
     *
     * Không kiểm tra "đã có job chưa" rồi mới chèn (hai request cùng lúc đều thấy "chưa"), mà chèn luôn và để
     * unique index trên cột active_questionnaire_id từ chối job thứ hai.
     */
    public Started start(long questionnaireId) {
        permissions.requireCanAnswer();
        AuthPrincipal principal = permissions.principal();
        long tenantId = principal.tenantId();
        requireQuestionnaire(questionnaireId);
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                Long jobId = transaction.execute(status -> {
                    long id = store.insertJob(tenantId, questionnaireId, principal.userId());
                    store.insertItems(tenantId, id, questionnaireId);
                    return id;
                });
                return new Started(snapshot(tenantId, jobId), true);
            } catch (DataIntegrityViolationException alreadyRunning) {
                Optional<Long> active = transaction.execute(status -> store.activeJobId(tenantId, questionnaireId));
                if (active.isPresent()) {
                    return new Started(snapshot(tenantId, active.get()), false);
                }
                // Job kia vừa kết thúc giữa hai câu lệnh: thử tạo lại
            }
        }
        throw new IllegalStateException("Could not start a draft job for questionnaire " + questionnaireId);
    }

    public JobSnapshot get(long jobId) {
        return snapshot(TenantContext.requireTenantId(), jobId);
    }

    public Optional<JobSnapshot> latest(long questionnaireId) {
        long tenantId = TenantContext.requireTenantId();
        requireQuestionnaire(questionnaireId);
        return transaction.execute(status -> store.latestJobId(tenantId, questionnaireId))
            .map(jobId -> snapshot(tenantId, jobId));
    }

    public JobSnapshot cancel(long jobId) {
        permissions.requireCanAnswer();
        long tenantId = TenantContext.requireTenantId();
        Boolean found = transaction.execute(status -> store.cancel(tenantId, jobId));
        if (!Boolean.TRUE.equals(found)) {
            throw new JobNotFoundException(jobId);
        }
        JobSnapshot snapshot = snapshot(tenantId, jobId);
        events.publish(snapshot);
        return snapshot;
    }

    public SseEmitter subscribe(long jobId) {
        return events.subscribe(get(jobId));
    }

    /** Dùng cả cho worker (đã đặt tenant của job vào security context). */
    JobSnapshot snapshot(long tenantId, long jobId) {
        return transaction.execute(status -> store.snapshot(tenantId, jobId))
            .orElseThrow(() -> new JobNotFoundException(jobId));
    }

    private void requireQuestionnaire(long questionnaireId) {
        long tenantId = TenantContext.requireTenantId();
        transaction.executeWithoutResult(status -> questionnaires.findVisibleById(questionnaireId)
            .filter(q -> q.getTenantId().equals(tenantId))
            .orElseThrow(() -> new QuestionnaireNotFoundException(questionnaireId)));
    }
}
