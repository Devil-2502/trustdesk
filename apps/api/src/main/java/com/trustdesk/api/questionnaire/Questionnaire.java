package com.trustdesk.api.questionnaire;

import java.time.LocalDateTime;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.Filter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.trustdesk.api.excel.ColumnMapping;
import com.trustdesk.api.tenant.TenantScopedEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Một bảng câu hỏi bảo mật khách gửi tới, thường là một file Excel. */
@Entity
@Table(name = "questionnaires")
@Filter(name = TenantScopedEntity.TENANT_FILTER)
public class Questionnaire extends TenantScopedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private QuestionnaireStatus status = QuestionnaireStatus.NEW;

    @Column(name = "original_filename")
    private String originalFilename;

    @Column(name = "storage_key")
    private String storageKey;

    @Column(name = "sheet_name", length = 100)
    private String sheetName;

    @Column(name = "question_column", length = 3)
    private String questionColumn;

    @Column(name = "answer_column", length = 3)
    private String answerColumn;

    @Column(name = "start_row")
    private Integer startRow;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected Questionnaire() {
    }

    public Questionnaire(String name) {
        this.name = name;
    }

    public static Questionnaire fromUpload(String name, String originalFilename, String storageKey) {
        Questionnaire questionnaire = new Questionnaire(name);
        questionnaire.originalFilename = originalFilename;
        questionnaire.storageKey = storageKey;
        questionnaire.status = QuestionnaireStatus.UPLOADED;
        return questionnaire;
    }

    public void applyMapping(ColumnMapping mapping) {
        this.sheetName = mapping.sheetName();
        this.questionColumn = mapping.questionColumn().toUpperCase();
        this.answerColumn = mapping.answerColumn().toUpperCase();
        this.startRow = mapping.startRow();
        this.status = QuestionnaireStatus.MAPPED;
    }

    public boolean hasFile() {
        return storageKey != null;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public QuestionnaireStatus getStatus() {
        return status;
    }

    public String getOriginalFilename() {
        return originalFilename;
    }

    public String getStorageKey() {
        return storageKey;
    }

    public String getSheetName() {
        return sheetName;
    }

    public String getQuestionColumn() {
        return questionColumn;
    }

    public String getAnswerColumn() {
        return answerColumn;
    }

    public Integer getStartRow() {
        return startRow;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
