package com.trustdesk.api.jobs;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import jakarta.servlet.http.HttpServletResponse;

@RestController
public class DraftJobController {

    private final DraftJobService service;

    public DraftJobController(DraftJobService service) {
        this.service = service;
    }

    /** 202 khi tạo job mới; 200 kèm job đang chạy nếu đã có (bấm hai lần không tạo hai job). */
    @PostMapping("/api/questionnaires/{id}/draft-jobs")
    public ResponseEntity<JobSnapshot> start(@PathVariable long id) {
        DraftJobService.Started started = service.start(id);
        return ResponseEntity.status(started.created() ? HttpStatus.ACCEPTED : HttpStatus.OK).body(started.job());
    }

    /** Job gần nhất của bảng hỏi, để UI mở lại trang vẫn thấy tiến độ. 204 nếu chưa từng có. */
    @GetMapping("/api/questionnaires/{id}/draft-jobs/latest")
    public ResponseEntity<JobSnapshot> latest(@PathVariable long id) {
        return service.latest(id).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @GetMapping("/api/draft-jobs/{jobId}")
    public JobSnapshot get(@PathVariable long jobId) {
        return service.get(jobId);
    }

    @DeleteMapping("/api/draft-jobs/{jobId}")
    public JobSnapshot cancel(@PathVariable long jobId) {
        return service.cancel(jobId);
    }

    /** Server-Sent Events: một sự kiện "progress" mỗi khi có câu xong; kết nối tự đóng khi job kết thúc. */
    // Không khai báo produces: lỗi (404...) vẫn trả về JSON như mọi endpoint khác; SseEmitter tự đặt text/event-stream
    @GetMapping("/api/draft-jobs/{jobId}/events")
    public SseEmitter events(@PathVariable long jobId, HttpServletResponse response) {
        // nginx: không gom response vào buffer, gửi từng sự kiện ngay
        response.setHeader("X-Accel-Buffering", "no");
        response.setHeader("Cache-Control", "no-cache");
        return service.subscribe(jobId);
    }
}
