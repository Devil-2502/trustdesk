package com.trustdesk.api.demo;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.trustdesk.api.storage.FileStorage;

/**
 * Mỗi đêm xoá các phiên demo đã hết hạn: tenant (mọi dữ liệu đi theo nhờ ON DELETE CASCADE), file đã upload,
 * và tài khoản demo không còn thuộc công ty nào. Tenant thật và tenant mẫu không bao giờ bị đụng tới.
 */
@Component
public class DemoCleanup {

    private static final Logger log = LoggerFactory.getLogger(DemoCleanup.class);

    private final JdbcTemplate jdbc;
    private final FileStorage storage;
    private final DemoLimits limits;
    private final boolean enabled;

    public DemoCleanup(JdbcTemplate jdbc, FileStorage storage, DemoLimits limits,
                       @Value("${trustdesk.demo.enabled:false}") boolean enabled) {
        this.jdbc = jdbc;
        this.storage = storage;
        this.limits = limits;
        this.enabled = enabled;
    }

    @Scheduled(cron = "${trustdesk.demo.cleanup-cron:0 0 3 * * *}", zone = "${trustdesk.demo.cleanup-zone:Asia/Ho_Chi_Minh}")
    void nightly() {
        if (enabled) {
            int removed = removeExpired();
            log.info("Demo cleanup removed {} expired demo tenant(s)", removed);
        }
    }

    /** @return số tenant demo đã xoá */
    public int removeExpired() {
        List<Long> expired = jdbc.queryForList(
            "SELECT id FROM tenants WHERE kind = 'DEMO' AND expires_at < NOW()", Long.class);
        for (Long tenantId : expired) {
            jdbc.update("DELETE FROM tenants WHERE id = ? AND kind = 'DEMO'", tenantId);
            storage.deletePrefix(tenantId + "/");
        }
        jdbc.update("""
            DELETE FROM users
            WHERE email LIKE ? AND NOT EXISTS (SELECT 1 FROM memberships m WHERE m.user_id = users.id)
            """, "%" + DemoSessionService.DEMO_EMAIL_DOMAIN);
        limits.forget(expired);
        return expired.size();
    }
}
