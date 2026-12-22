package com.trustdesk.api.jobs;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import jakarta.annotation.PreDestroy;

/**
 * Đẩy tiến độ job lên trình duyệt bằng Server-Sent Events.
 *
 * Worker gọi {@link #publish} sau mỗi câu; mọi tab đang mở job đó nhận được ngay, không cần hỏi lại liên tục.
 * Một dòng "ping" mỗi 15 giây giữ kết nối qua proxy. Danh sách kết nối nằm trong bộ nhớ: đủ cho một
 * instance API; nhiều instance thì cần Redis pub/sub hoặc tương tự (ghi trong ADR).
 */
@Component
public class DraftJobEvents {

    private static final Logger log = LoggerFactory.getLogger(DraftJobEvents.class);
    private static final Duration TIMEOUT = Duration.ofMinutes(30);
    private static final Duration HEARTBEAT = Duration.ofSeconds(15);

    private final Map<Long, Set<SseEmitter>> subscribers = new ConcurrentHashMap<>();
    private final ScheduledExecutorService heartbeat = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "sse-heartbeat");
        thread.setDaemon(true);
        return thread;
    });

    public DraftJobEvents() {
        heartbeat.scheduleAtFixedRate(this::ping, HEARTBEAT.toSeconds(), HEARTBEAT.toSeconds(), TimeUnit.SECONDS);
    }

    /** Gửi ngay trạng thái hiện tại; job đã kết thúc thì đóng kết nối luôn. */
    SseEmitter subscribe(JobSnapshot current) {
        SseEmitter emitter = new SseEmitter(TIMEOUT.toMillis());
        if (current.finished()) {
            send(current.id(), emitter, current);
            emitter.complete();
            return emitter;
        }
        Set<SseEmitter> set = subscribers.computeIfAbsent(current.id(), id -> ConcurrentHashMap.newKeySet());
        set.add(emitter);
        Runnable remove = () -> remove(current.id(), emitter);
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(error -> remove.run());
        // Đăng ký trước rồi mới gửi trạng thái: không bỏ lỡ sự kiện nào xảy ra ở giữa
        send(current.id(), emitter, current);
        return emitter;
    }

    void publish(JobSnapshot snapshot) {
        Set<SseEmitter> set = subscribers.get(snapshot.id());
        if (set == null) {
            return;
        }
        for (SseEmitter emitter : set) {
            send(snapshot.id(), emitter, snapshot);
            if (snapshot.finished()) {
                emitter.complete();
            }
        }
        if (snapshot.finished()) {
            subscribers.remove(snapshot.id());
        }
    }

    private void send(long jobId, SseEmitter emitter, JobSnapshot snapshot) {
        try {
            emitter.send(SseEmitter.event().name("progress").data(snapshot, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            // Trình duyệt đã đóng tab
            remove(jobId, emitter);
        }
    }

    private void ping() {
        subscribers.forEach((jobId, set) -> {
            for (SseEmitter emitter : set) {
                try {
                    emitter.send(SseEmitter.event().comment("ping"));
                } catch (IOException | IllegalStateException e) {
                    remove(jobId, emitter);
                }
            }
        });
    }

    private void remove(long jobId, SseEmitter emitter) {
        subscribers.computeIfPresent(jobId, (id, set) -> {
            set.remove(emitter);
            return set.isEmpty() ? null : set;
        });
    }

    int subscriberCount(long jobId) {
        Set<SseEmitter> set = subscribers.get(jobId);
        return set == null ? 0 : set.size();
    }

    @PreDestroy
    void shutdown() {
        heartbeat.shutdownNow();
        subscribers.values().forEach(set -> set.forEach(SseEmitter::complete));
        subscribers.clear();
        log.debug("SSE subscribers closed");
    }
}
