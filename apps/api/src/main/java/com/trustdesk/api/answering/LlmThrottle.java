package com.trustdesk.api.answering;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.trustdesk.api.docservice.DraftUnavailableException;

/**
 * Giãn cách các lần gọi LLM cho vừa giới hạn request/phút của API (ví dụ Gemini free tier).
 *
 * Mỗi lần gọi "đặt chỗ" một khe thời gian; nhiều worker cùng chờ thì xếp hàng lần lượt.
 * Câu lấy từ kho đã duyệt không đi qua đây nên không phải chờ.
 */
@Component
public class LlmThrottle {

    private final long intervalNanos;
    private long nextSlot = Long.MIN_VALUE;

    public LlmThrottle(@Value("${trustdesk.llm.min-interval:PT0S}") Duration minInterval) {
        this.intervalNanos = minInterval.toNanos();
    }

    public void acquire() {
        if (intervalNanos <= 0) {
            return;
        }
        long waitNanos;
        synchronized (this) {
            long now = System.nanoTime();
            long slot = nextSlot == Long.MIN_VALUE ? now : Math.max(now, nextSlot);
            nextSlot = slot + intervalNanos;
            waitNanos = slot - now;
        }
        if (waitNanos > 0) {
            try {
                Thread.sleep(Duration.ofNanos(waitNanos));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new DraftUnavailableException("Interrupted while waiting for the LLM rate limit",
                    DraftUnavailableException.NO_RESPONSE);
            }
        }
    }
}
