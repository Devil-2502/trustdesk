package com.trustdesk.api.library;

import java.time.LocalDateTime;

import org.hibernate.annotations.Filter;

import com.trustdesk.api.tenant.TenantScopedEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Câu trả lời đã được người duyệt, lưu lại để dùng cho các bảng hỏi sau. */
@Entity
@Table(name = "approved_answers")
@Filter(name = TenantScopedEntity.TENANT_FILTER)
public class ApprovedAnswer extends TenantScopedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "question_hash", nullable = false, length = 64)
    private String questionHash;

    @Column(name = "question_text", nullable = false, columnDefinition = "TEXT")
    private String questionText;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String answer;

    @Column(name = "answer_type", length = 30)
    private String answerType;

    @Column(name = "citations_json", columnDefinition = "TEXT")
    private String citationsJson;

    @Column(name = "source_question_id")
    private Long sourceQuestionId;

    @Column(name = "approved_at", nullable = false)
    private LocalDateTime approvedAt;

    @Column(name = "times_reused", nullable = false)
    private int timesReused;

    protected ApprovedAnswer() {
    }

    public ApprovedAnswer(String questionHash) {
        this.questionHash = questionHash;
    }

    /** Duyệt lại cùng câu hỏi thì câu trả lời mới nhất thay câu cũ. */
    void update(String questionText, String answer, String answerType, String citationsJson, Long sourceQuestionId,
                LocalDateTime approvedAt) {
        this.questionText = questionText;
        this.answer = answer;
        this.answerType = answerType;
        this.citationsJson = citationsJson;
        this.sourceQuestionId = sourceQuestionId;
        this.approvedAt = approvedAt;
    }

    void markReused() {
        this.timesReused++;
    }

    public Long getId() {
        return id;
    }

    public String getQuestionHash() {
        return questionHash;
    }

    public String getQuestionText() {
        return questionText;
    }

    public String getAnswer() {
        return answer;
    }

    public String getAnswerType() {
        return answerType;
    }

    public String getCitationsJson() {
        return citationsJson;
    }

    public Long getSourceQuestionId() {
        return sourceQuestionId;
    }

    public LocalDateTime getApprovedAt() {
        return approvedAt;
    }

    public int getTimesReused() {
        return timesReused;
    }
}
