package com.trustdesk.api.questionnaire;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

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

    @GetMapping
    public List<QuestionnaireResponse> list() {
        return service.list();
    }

    @GetMapping("/{id}")
    public QuestionnaireResponse get(@PathVariable Long id) {
        return service.get(id);
    }
}
