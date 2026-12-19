package com.trustdesk.api.questionnaire;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.trustdesk.api.excel.SheetPreview;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/questionnaires")
public class QuestionnaireController {

    private final QuestionnaireService service;

    public QuestionnaireController(QuestionnaireService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public QuestionnaireResponse create(@Valid @RequestBody CreateQuestionnaireRequest request) {
        return service.create(request);
    }

    /** Upload file Excel: multipart/form-data với trường "file". */
    @PostMapping(path = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public QuestionnaireResponse upload(@RequestPart("file") MultipartFile file) {
        return service.upload(file);
    }

    @GetMapping
    public List<QuestionnaireResponse> list() {
        return service.list();
    }

    @GetMapping("/{id}")
    public QuestionnaireResponse get(@PathVariable Long id) {
        return service.get(id);
    }

    /** Xem trước vài dòng đầu của một sheet để chọn cột. Bỏ trống sheet thì lấy sheet đang mở. */
    @GetMapping("/{id}/preview")
    public SheetPreview preview(@PathVariable Long id,
                                @RequestParam(required = false) String sheet,
                                @RequestParam(defaultValue = "20") int rows) {
        return service.preview(id, sheet, rows);
    }

    @PutMapping("/{id}/mapping")
    public MappingResponse map(@PathVariable Long id, @Valid @RequestBody MappingRequest request) {
        return service.map(id, request);
    }

    @GetMapping("/{id}/questions")
    public List<QuestionResponse> questions(@PathVariable Long id) {
        return service.questions(id);
    }
}
