package com.trustdesk.api.review;

import java.util.Set;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.trustdesk.api.questionnaire.QuestionStatus;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;

@RestController
public class ReviewController {

    private final ReviewService review;

    public ReviewController(ReviewService review) {
        this.review = review;
    }

    /**
     * Ví dụ: /api/review?status=NEEDS_REVIEW&assignee=me
     * status lặp lại được (status=DRAFT&status=NEEDS_REVIEW); bỏ trống thì lấy mọi câu chưa duyệt.
     */
    @GetMapping("/api/review")
    public ReviewPage queue(@RequestParam(name = "status", required = false) Set<QuestionStatus> statuses,
                            @RequestParam(defaultValue = "all")
                            @Pattern(regexp = "all|me|unassigned|\\d{1,18}") String assignee,
                            @RequestParam(defaultValue = "0") @Min(0) int page,
                            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        return review.queue(statuses, assignee, page, size);
    }

    /** Giao câu hỏi cho một thành viên (OWNER hoặc REVIEWER). userId null để bỏ giao. */
    @PutMapping("/api/questions/{questionId}/assignee")
    public ReviewItem assign(@PathVariable Long questionId, @RequestBody AssignRequest request) {
        return review.assign(questionId, request);
    }
}
