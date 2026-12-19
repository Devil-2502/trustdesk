package com.trustdesk.api.retrieval;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Endpoint debug: gõ một câu hỏi, xem các chunk mà AI sẽ nhận làm ngữ cảnh và vì sao chúng được chọn.
 * Dùng để đo và tinh chỉnh chất lượng truy xuất trước khi gắn LLM vào (tuần 4).
 *
 * Ràng buộc trên tham số (@NotBlank, @Max...) được Spring tự kiểm tra và trả 400 khi sai.
 */
@RestController
@RequestMapping("/api/search")
public class SearchController {

    private final RetrievalService retrieval;

    public SearchController(RetrievalService retrieval) {
        this.retrieval = retrieval;
    }

    @GetMapping
    public SearchResponse search(@RequestParam("q") @NotBlank @Size(max = 1000) String query,
                                 @RequestParam(defaultValue = "6") @Min(1) @Max(20) int k,
                                 @RequestParam(defaultValue = "hybrid")
                                 @Pattern(regexp = "(?i)hybrid|fulltext|vector") String mode) {
        return retrieval.search(query.trim(), k, SearchMode.parse(mode));
    }
}
