package com.trustdesk.api.demo;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.trustdesk.api.common.PermissionDeniedException;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;

/**
 * Giới hạn lượt dùng của bản demo công khai bằng Bucket4j (token bucket), để một người hay một bot
 * không đốt hết quota Gemini miễn phí của cả demo.
 *
 * - Tạo phiên demo: tối đa N phiên mỗi giờ cho mỗi địa chỉ IP.
 * - Gọi LLM: tối đa N lượt mỗi ngày cho mỗi tenant demo, và N lượt mỗi ngày cho toàn bộ demo.
 *   Câu lấy từ kho đã duyệt không tính, vì không gọi LLM.
 * - Upload tài liệu (tốn lượt tạo embedding): tối đa N file mỗi ngày cho mỗi tenant demo.
 *
 * Tenant thật (REGULAR) không bị giới hạn. Bucket nằm trong bộ nhớ: đủ cho một instance;
 * nhiều instance thì dùng bucket4j-mysql hoặc Redis để các instance dùng chung bộ đếm.
 */
@Component
public class DemoLimits {

    private final JdbcTemplate jdbc;
    private final int sessionsPerIpPerHour;
    private final int llmCallsPerTenantPerDay;
    private final int uploadsPerTenantPerDay;

    private final Map<String, Bucket> sessionsByIp = new ConcurrentHashMap<>();
    private final Map<Long, Bucket> llmByTenant = new ConcurrentHashMap<>();
    private final Map<Long, Bucket> uploadsByTenant = new ConcurrentHashMap<>();
    private final Map<Long, Boolean> demoTenants = new ConcurrentHashMap<>();
    private final Bucket llmGlobal;

    public DemoLimits(JdbcTemplate jdbc,
                      @Value("${trustdesk.demo.sessions-per-ip-per-hour:5}") int sessionsPerIpPerHour,
                      @Value("${trustdesk.demo.llm-calls-per-tenant-per-day:30}") int llmCallsPerTenantPerDay,
                      @Value("${trustdesk.demo.llm-calls-per-day:500}") int llmCallsPerDay,
                      @Value("${trustdesk.demo.uploads-per-tenant-per-day:3}") int uploadsPerTenantPerDay) {
        this.jdbc = jdbc;
        this.sessionsPerIpPerHour = sessionsPerIpPerHour;
        this.llmCallsPerTenantPerDay = llmCallsPerTenantPerDay;
        this.uploadsPerTenantPerDay = uploadsPerTenantPerDay;
        this.llmGlobal = daily(llmCallsPerDay);
    }

    /** Gọi trước khi tạo một phiên demo mới cho địa chỉ IP này. */
    public void beforeNewSession(String ip) {
        Bucket bucket = sessionsByIp.computeIfAbsent(ip, key -> Bucket.builder()
            .addLimit(Bandwidth.builder()
                .capacity(sessionsPerIpPerHour)
                .refillGreedy(sessionsPerIpPerHour, Duration.ofHours(1))
                .build())
            .build());
        if (!bucket.tryConsume(1)) {
            throw new DemoLimitException("Too many demo sessions from your network; try again in an hour");
        }
    }

    /** Gọi ngay trước mỗi lần gọi LLM. Không làm gì với tenant thật. */
    public void beforeLlmCall(long tenantId) {
        if (!isDemo(tenantId)) {
            return;
        }
        Bucket tenant = llmByTenant.computeIfAbsent(tenantId, id -> daily(llmCallsPerTenantPerDay));
        if (!tenant.tryConsume(1)) {
            throw new DemoLimitException("This demo has used its " + llmCallsPerTenantPerDay
                + " AI drafts for today. Answers reused from the approved library are still free.");
        }
        if (!llmGlobal.tryConsume(1)) {
            tenant.addTokens(1); // không phải lỗi của tenant này: trả lại lượt
            throw new DemoLimitException("The public demo has reached its AI budget for today; try again tomorrow");
        }
    }

    /** Gọi trước khi upload một tài liệu (mỗi tài liệu tốn lượt tạo embedding). */
    public void beforeUpload(long tenantId) {
        if (!isDemo(tenantId)) {
            return;
        }
        Bucket bucket = uploadsByTenant.computeIfAbsent(tenantId, id -> daily(uploadsPerTenantPerDay));
        if (!bucket.tryConsume(1)) {
            throw new DemoLimitException("The demo allows " + uploadsPerTenantPerDay + " document uploads per day");
        }
    }

    /** Tenant demo không được thêm người hay đổi vai trò (tránh dùng demo để tạo tài khoản thật). */
    public void requireNotDemo(long tenantId, String action) {
        if (isDemo(tenantId)) {
            throw new PermissionDeniedException(action + " is disabled in the demo");
        }
    }

    public boolean isDemo(long tenantId) {
        return demoTenants.computeIfAbsent(tenantId, id -> {
            String kind = jdbc.query("SELECT kind FROM tenants WHERE id = ?",
                rs -> rs.next() ? rs.getString(1) : null, id);
            return DemoTemplate.KIND_DEMO.equals(kind);
        });
    }

    /** Dọn bộ đếm của các tenant đã bị xoá; bộ đếm theo IP thì làm mới mỗi đêm. */
    void forget(Iterable<Long> tenantIds) {
        for (Long id : tenantIds) {
            llmByTenant.remove(id);
            uploadsByTenant.remove(id);
            demoTenants.remove(id);
        }
        sessionsByIp.clear();
    }

    /** Hạn mức theo ngày: hết thì chờ tới chu kỳ sau, nạp lại đủ một lần. */
    private static Bucket daily(int perDay) {
        return Bucket.builder()
            .addLimit(Bandwidth.builder()
                .capacity(perDay)
                .refillIntervally(perDay, Duration.ofDays(1))
                .build())
            .build();
    }
}
