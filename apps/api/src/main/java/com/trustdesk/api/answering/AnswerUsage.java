package com.trustdesk.api.answering;

import java.time.LocalDateTime;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.Filter;

import com.trustdesk.api.tenant.TenantScopedEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Một lần soạn câu trả lời: gọi LLM (tốn token) hoặc lấy từ kho đã duyệt (không tốn gì). */
@Entity
@Table(name = "answer_usage")
@Filter(name = TenantScopedEntity.TENANT_FILTER)
public class AnswerUsage extends TenantScopedEntity {

    public static final String LLM = "LLM";
    public static final String LIBRARY = "LIBRARY";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "questionnaire_id")
    private Long questionnaireId;

    @Column(name = "question_id")
    private Long questionId;

    @Column(nullable = false, length = 10)
    private String source;

    @Column(length = 100)
    private String model;

    @Column(name = "prompt_tokens")
    private Integer promptTokens;

    @Column(name = "output_tokens")
    private Integer outputTokens;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected AnswerUsage() {
    }

    public AnswerUsage(Long questionnaireId, Long questionId, String source, String model, Integer promptTokens,
                       Integer outputTokens) {
        this.questionnaireId = questionnaireId;
        this.questionId = questionId;
        this.source = source;
        this.model = model == null ? null : model.substring(0, Math.min(model.length(), 100));
        this.promptTokens = promptTokens;
        this.outputTokens = outputTokens;
    }
}
