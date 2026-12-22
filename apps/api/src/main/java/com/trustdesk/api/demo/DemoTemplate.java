package com.trustdesk.api.demo;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.trustdesk.api.answering.AnswerDraftService;
import com.trustdesk.api.claims.ClaimRequest;
import com.trustdesk.api.claims.ClaimService;
import com.trustdesk.api.claims.Framework;
import com.trustdesk.api.docservice.DraftUnavailableException;
import com.trustdesk.api.knowledge.DocumentService;
import com.trustdesk.api.questionnaire.MappingRequest;
import com.trustdesk.api.questionnaire.QuestionResponse;
import com.trustdesk.api.questionnaire.QuestionStatus;
import com.trustdesk.api.questionnaire.QuestionnaireResponse;
import com.trustdesk.api.questionnaire.QuestionnaireService;
import com.trustdesk.api.questionnaire.StatusRequest;
import com.trustdesk.api.security.AuthPrincipal;
import com.trustdesk.api.storage.FileStorage;
import com.trustdesk.api.user.Role;

/**
 * Tenant mẫu của demo: nạp một lần, mọi phiên demo sao chép từ đây.
 *
 * Dữ liệu được nạp qua đúng các service người dùng vẫn dùng (upload policy, khai chứng nhận, import bảng hỏi,
 * AI soạn, duyệt), nên tenant mẫu giống hệt một công ty đã dùng TrustDesk được một thời gian:
 * - 7 policy của công ty hư cấu Acme Software, đã cắt đoạn và tạo embedding;
 * - chứng nhận SOC 2 đã hết hạn (để thấy cảnh báo) và không có ISO 27001;
 * - bảng hỏi thứ nhất (42 câu) đã được AI soạn, các câu tin cậy cao đã duyệt và vào kho câu trả lời;
 * - bảng hỏi của khách hàng thứ hai (47 câu) còn trống: bấm "AI soạn" sẽ thấy phần lớn câu lấy từ kho.
 *
 * Tốn khoảng 45 lượt gọi LLM, một lần duy nhất. Mỗi phiên demo sau đó chỉ sao chép bằng SQL, không gọi LLM.
 * Đổi dữ liệu mẫu thì tăng {@link #SEED_VERSION}: lần khởi động sau tenant mẫu được nạp lại.
 */
@Component
public class DemoTemplate {

    private static final Logger log = LoggerFactory.getLogger(DemoTemplate.class);

    static final int SEED_VERSION = 1;
    static final String KIND_TEMPLATE = "TEMPLATE";
    static final String KIND_DEMO = "DEMO";
    static final String TEMPLATE_EMAIL = "demo-template@trustdesk.invalid";
    static final String READY = "READY";
    private static final String SEEDING = "SEEDING";
    private static final String FAILED = "FAILED";
    private static final Duration STALE_SEEDING = Duration.ofMinutes(30);

    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final List<String> POLICIES = List.of(
        "01-information-security-policy.md",
        "02-access-control-policy.md",
        "03-cryptography-and-data-protection.md",
        "04-infrastructure-and-operations-security.md",
        "05-incident-response-plan.md",
        "06-business-continuity-and-backup.md",
        "07-vendor-and-compliance.md");

    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;
    private final DocumentService documents;
    private final ClaimService claims;
    private final QuestionnaireService questionnaires;
    private final AnswerDraftService drafts;
    private final FileStorage storage;
    private final TransactionTemplate transaction;
    private final boolean enabled;
    private final boolean seedOnStartup;

    public DemoTemplate(JdbcTemplate jdbc, PasswordEncoder passwordEncoder, DocumentService documents,
                        ClaimService claims, QuestionnaireService questionnaires, AnswerDraftService drafts,
                        FileStorage storage, PlatformTransactionManager transactionManager,
                        @Value("${trustdesk.demo.enabled:false}") boolean enabled,
                        @Value("${trustdesk.demo.seed-on-startup:true}") boolean seedOnStartup) {
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.documents = documents;
        this.claims = claims;
        this.questionnaires = questionnaires;
        this.drafts = drafts;
        this.storage = storage;
        this.transaction = new TransactionTemplate(transactionManager);
        this.enabled = enabled;
        this.seedOnStartup = seedOnStartup;
    }

    /** Trạng thái để trang đăng nhập biết có hiện nút "Thử demo" không. */
    public record Status(boolean enabled, boolean ready, String message) {
    }

    private record State(Long tenantId, String status, int version, String message, Instant updatedAt) {
    }

    public boolean enabled() {
        return enabled;
    }

    public Status status() {
        if (!enabled) {
            return new Status(false, false, null);
        }
        State state = state();
        boolean ready = isReady(state);
        String message = ready ? null
            : state == null || SEEDING.equals(state.status()) ? "The demo data is being prepared; try again in a few minutes"
            : state.message();
        return new Status(true, ready, message);
    }

    /** Id tenant mẫu đã sẵn sàng; ném lỗi 503 nếu chưa. */
    long readyTenantId() {
        if (!enabled) {
            throw new DemoDisabledException();
        }
        State state = state();
        if (!isReady(state)) {
            throw new DemoUnavailableException(status().message());
        }
        return state.tenantId();
    }

    // ---- Nạp dữ liệu mẫu -----------------------------------------------------------------------------------

    @EventListener(ApplicationReadyEvent.class)
    void seedOnStartup() {
        if (enabled && seedOnStartup) {
            // Không chặn quá trình khởi động: nạp mẫu mất vài phút vì các lần gọi LLM được giãn cách
            Thread thread = new Thread(this::ensureTemplate, "demo-seed");
            thread.setDaemon(true);
            thread.start();
        }
    }

    /** Lần nạp trước lỗi (chưa có key, hết quota...): thử lại định kỳ. */
    @Scheduled(fixedDelayString = "${trustdesk.demo.retry-interval:PT1H}",
        initialDelayString = "${trustdesk.demo.retry-interval:PT1H}")
    void retryIfNeeded() {
        if (enabled && seedOnStartup) {
            ensureTemplate();
        }
    }

    /** Nạp tenant mẫu nếu chưa có, đã cũ (SEED_VERSION đổi) hoặc lần trước lỗi. An toàn khi gọi nhiều lần. */
    public synchronized void ensureTemplate() {
        if (!enabled) {
            return;
        }
        State state = state();
        if (isReady(state) && state.version() == SEED_VERSION) {
            return;
        }
        if (state != null && SEEDING.equals(state.status())
                && state.updatedAt().isAfter(Instant.now().minus(STALE_SEEDING))) {
            log.info("Demo template is being seeded by another instance");
            return;
        }
        long[] ids = transaction.execute(status -> startSeeding(state));
        long tenantId = ids[0];
        long userId = ids[1];
        log.info("Seeding the demo template (tenant {})", tenantId);
        try {
            runAs(userId, tenantId, this::seed);
            jdbc.update("UPDATE demo_template SET status = ?, message = NULL WHERE id = 1", READY);
            log.info("Demo template ready");
        } catch (RuntimeException e) {
            log.warn("Seeding the demo template failed: {}", e.getMessage());
            jdbc.update("UPDATE demo_template SET status = ?, message = ? WHERE id = 1", FAILED,
                truncate("The demo data could not be prepared: " + e.getMessage()));
        }
    }

    /** Xoá tenant mẫu cũ (nếu có), tạo tenant mẫu mới và người dùng hệ thống để nạp dữ liệu. */
    private long[] startSeeding(State previous) {
        if (previous != null && previous.tenantId() != null) {
            storage.deletePrefix(previous.tenantId() + "/");
            jdbc.update("DELETE FROM tenants WHERE id = ?", previous.tenantId());
        }
        long tenantId = DemoSql.insertTenant(jdbc, "Acme Software (demo template)", KIND_TEMPLATE, null);
        List<Long> existing = jdbc.queryForList("SELECT id FROM users WHERE email = ?", Long.class, TEMPLATE_EMAIL);
        long userId = existing.isEmpty()
            // Mật khẩu ngẫu nhiên không ai biết: tài khoản này không đăng nhập được
            ? DemoSql.insertUser(jdbc, TEMPLATE_EMAIL, passwordEncoder.encode(UUID.randomUUID().toString()))
            : existing.get(0);
        jdbc.update("INSERT INTO memberships (user_id, tenant_id, role) VALUES (?, ?, 'OWNER')", userId, tenantId);
        jdbc.update("""
            INSERT INTO demo_template (id, tenant_id, status, seed_version, message) VALUES (1, ?, ?, ?, NULL)
            ON DUPLICATE KEY UPDATE tenant_id = VALUES(tenant_id), status = VALUES(status),
                                    seed_version = VALUES(seed_version), message = NULL
            """, tenantId, SEEDING, SEED_VERSION);
        return new long[] {tenantId, userId};
    }

    private void seed() {
        for (String policy : POLICIES) {
            documents.upload(new InMemoryFile(policy, "text/markdown", resource("demo/policies/" + policy)));
        }
        claims.put(Framework.SOC2, new ClaimRequest(true, LocalDate.of(2026, 6, 30),
            "SOC 2 Type II report, period 1 January - 30 June 2025"));
        claims.put(Framework.ISO27001, new ClaimRequest(false, null, "ISO/IEC 27001 certification planned for 2027"));

        QuestionnaireResponse first = questionnaires.upload(new InMemoryFile(
            "Acme vendor security questionnaire.xlsx", XLSX, resource("demo/sample-vendor-security-questionnaire.xlsx")));
        questionnaires.map(first.id(), new MappingRequest("Questionnaire", "B", "C", 4));
        for (QuestionResponse question : questionnaires.questions(first.id())) {
            draftWithRetry(first.id(), question.id());
        }
        // Người duyệt chấp nhận các câu tin cậy cao; câu cần xem lại (ví dụ SOC 2 hết hạn) để trong hàng đợi review
        for (QuestionResponse question : questionnaires.questions(first.id())) {
            if (question.status() == QuestionStatus.DRAFT && question.answer() != null) {
                questionnaires.changeStatus(first.id(), question.id(),
                    new StatusRequest(QuestionStatus.APPROVED, question.version()));
            }
        }

        QuestionnaireResponse second = questionnaires.upload(new InMemoryFile(
            "Globex supplier security assessment.xlsx", XLSX, resource("demo/second-customer-questionnaire.xlsx")));
        questionnaires.map(second.id(), new MappingRequest("Security Assessment", "C", "D", 4));
    }

    private void draftWithRetry(Long questionnaireId, Long questionId) {
        for (int attempt = 1; ; attempt++) {
            try {
                drafts.draft(questionnaireId, questionId);
                return;
            } catch (DraftUnavailableException e) {
                if (!e.isRetryable() || attempt >= 5) {
                    throw e;
                }
                sleep(Duration.ofSeconds(20L * attempt));
            }
        }
    }

    // ---- Hỗ trợ ---------------------------------------------------------------------------------------------

    private State state() {
        List<State> rows = jdbc.query(
            "SELECT tenant_id, status, seed_version, message, updated_at FROM demo_template WHERE id = 1",
            (rs, i) -> {
                long tenantId = rs.getLong("tenant_id");
                Long tenant = rs.wasNull() ? null : tenantId;
                Timestamp updated = rs.getTimestamp("updated_at");
                return new State(tenant, rs.getString("status"), rs.getInt("seed_version"),
                    rs.getString("message"), updated == null ? Instant.EPOCH : updated.toInstant());
            });
        return rows.isEmpty() ? null : rows.get(0);
    }

    private static boolean isReady(State state) {
        return state != null && READY.equals(state.status()) && state.tenantId() != null;
    }

    private static void runAs(long userId, long tenantId, Runnable work) {
        AuthPrincipal principal = new AuthPrincipal(userId, tenantId, Role.OWNER);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
            principal, null, List.of(new SimpleGrantedAuthority("ROLE_OWNER"))));
        try {
            work.run();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private static byte[] resource(String path) {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Missing demo resource " + path, e);
        }
    }

    private static void sleep(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while seeding the demo", e);
        }
    }

    private static String truncate(String text) {
        return text.length() <= 500 ? text : text.substring(0, 500);
    }
}
