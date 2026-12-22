package com.trustdesk.api.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Bật @Scheduled: dọn phiên demo hết hạn mỗi đêm, thử nạp lại dữ liệu demo nếu lần trước lỗi. */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
