package com.trustdesk.api.questionnaire;

import java.time.LocalDateTime;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.Filter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.trustdesk.api.tenant.TenantScopedEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** Một câu hỏi, nhớ vị trí dòng trong file gốc để export ghi đúng ô. */
@Entity
@Table(name = "questions")
@Filter(name = TenantScopedEntity.TENANT_FILTER)
public class Question extends TenantScopedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "questionnaire_id", nullable = false)
    private Questionnaire questionnaire;

    @Column(name = "sheet_name", nullable = false, length = 100)
    private String sheetName;

    /** Tính từ 0 như Apache POI. Số dòng hiển thị trong Excel là rowIndex + 1. */
    @Column(name = "row_index", nullable = false)
    private Integer rowIndex;

    // columnDefinition để ddl-auto=validate so khớp với kiểu TEXT trong MySQL
    @Column(nullable = false, columnDefinition = "TEXT")
    private String text;

    @Column(columnDefinition = "TEXT")
    private String answer;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private QuestionStatus status = QuestionStatus.EMPTY;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected Question() {
    }

    public Question(Questionnaire questionnaire, String sheetName, int rowIndex, String text) {
        this.questionnaire = questionnaire;
        this.sheetName = sheetName;
        this.rowIndex = rowIndex;
        this.text = text;
    }

    /** Câu trả lời rỗng nghĩa là xóa câu trả lời. Sửa tay thì về DRAFT, chờ người duyệt. */
    public void updateAnswer(String newAnswer) {
        String trimmed = newAnswer == null ? null : newAnswer.trim();
        this.answer = trimmed == null || trimmed.isEmpty() ? null : trimmed;
        this.status = this.answer == null ? QuestionStatus.EMPTY : QuestionStatus.DRAFT;
    }

    public Long getId() {
        return id;
    }

    public Questionnaire getQuestionnaire() {
        return questionnaire;
    }

    public String getSheetName() {
        return sheetName;
    }

    public Integer getRowIndex() {
        return rowIndex;
    }

    public String getText() {
        return text;
    }

    public String getAnswer() {
        return answer;
    }

    public QuestionStatus getStatus() {
        return status;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
