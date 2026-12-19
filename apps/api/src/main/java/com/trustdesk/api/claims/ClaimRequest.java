package com.trustdesk.api.claims;

import java.time.LocalDate;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * @param validUntil ngày hết hạn của chứng chỉ, hoặc với SOC 2 thường là cuối kỳ báo cáo + 12 tháng
 * @param evidence   bằng chứng ở đâu, ví dụ "SOC 2 Type II report, period Jan-Jun 2025, in Drive/Audits"
 */
public record ClaimRequest(@NotNull Boolean held, LocalDate validUntil, @Size(max = 500) String evidence) {
}
