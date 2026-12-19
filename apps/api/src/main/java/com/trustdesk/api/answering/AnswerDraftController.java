package com.trustdesk.api.answering;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AnswerDraftController {

    private final AnswerDraftService service;

    public AnswerDraftController(AnswerDraftService service) {
        this.service = service;
    }

    /**
     * Nhờ AI soạn câu trả lời kèm trích dẫn đã kiểm tra, rồi lưu vào câu hỏi.
     * Câu đã APPROVED thì trả 409: phải mở lại (status DRAFT) trước.
     */
    @PostMapping("/api/questionnaires/{id}/questions/{questionId}/draft")
    public VerifiedDraft draft(@PathVariable Long id, @PathVariable Long questionId) {
        return service.draft(id, questionId);
    }
}
