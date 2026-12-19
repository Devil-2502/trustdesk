package com.trustdesk.api.questionnaire;

import java.time.LocalDateTime;
import java.util.List;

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
import jakarta.persistence.Version;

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

    /** YES, NO, PARTIAL, NOT_ENOUGH_INFORMATION: phân loại của AI, null nếu chưa có. */
    @Column(name = "answer_type", length = 30)
    private String answerType;

    /** HIGH, MEDIUM, LOW: do hệ thống tính từ kết quả kiểm tra trích dẫn; null khi người sửa tay. */
    @Column(length = 10)
    private String confidence;

    @Column(name = "answered_by", length = 10)
    private String answeredBy;

    @Column(name = "answered_at")
    private LocalDateTime answeredAt;

    /** Lý do cần người xem lại, mỗi dòng một lý do. */
    @Column(columnDefinition = "TEXT")
    private String warnings;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private QuestionStatus status = QuestionStatus.EMPTY;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /** Thành viên được giao trả lời câu này; null nếu chưa giao. */
    @Column(name = "assignee_id")
    private Long assigneeId;

    /** Khoá lạc quan: Hibernate tăng sau mỗi lần sửa; hai transaction cùng sửa thì cái sau thất bại. */
    @Version
    @Column(nullable = false)
    private long version;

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
        // Người sửa tay: độ tin cậy và cảnh báo của AI không còn đúng với nội dung mới
        this.confidence = null;
        this.warnings = null;
        this.answeredBy = this.answer == null ? null : "HUMAN";
        this.answeredAt = this.answer == null ? null : LocalDateTime.now();
        if (this.answer == null) {
            this.answerType = null;
        }
    }

    /** Ghi câu trả lời do AI soạn (đã qua kiểm tra). Không ghi đè câu đã được duyệt. */
    public void applyAiDraft(String newAnswer, String answerType, String confidence, QuestionStatus status,
                             List<String> warnings) {
        applyGenerated("AI", newAnswer, answerType, confidence, status, warnings);
    }

    /** Ghi câu trả lời lấy từ kho câu trả lời đã duyệt. */
    public void applyLibraryAnswer(String newAnswer, String answerType, String confidence, QuestionStatus status,
                                   List<String> warnings) {
        applyGenerated("LIBRARY", newAnswer, answerType, confidence, status, warnings);
    }

    private void applyGenerated(String source, String newAnswer, String answerType, String confidence,
                                QuestionStatus status, List<String> warnings) {
        if (this.status == QuestionStatus.APPROVED) {
            throw new InvalidAnswerStateException("This answer is approved; reopen it before drafting again");
        }
        String trimmed = newAnswer == null ? "" : newAnswer.trim();
        this.answer = trimmed.isEmpty() ? null : trimmed;
        this.answerType = answerType;
        this.confidence = confidence;
        this.status = this.answer == null ? QuestionStatus.NEEDS_REVIEW : status;
        this.warnings = warnings == null || warnings.isEmpty() ? null : String.join("\n", warnings);
        this.answeredBy = source;
        this.answeredAt = LocalDateTime.now();
    }

    /** Ném lỗi nếu người dùng đang sửa trên một phiên bản cũ của câu hỏi. */
    public void requireVersion(Long expected) {
        if (expected != null && expected != this.version) {
            throw new AnswerConflictException();
        }
    }

    /** Duyệt (APPROVED), mở lại (DRAFT) hoặc đánh dấu cần xem lại (NEEDS_REVIEW). */
    public void changeStatus(QuestionStatus newStatus) {
        if (newStatus == QuestionStatus.EMPTY) {
            throw new InvalidAnswerStateException("Clear the answer instead of setting the status to EMPTY");
        }
        if (this.answer == null) {
            throw new InvalidAnswerStateException("This question has no answer yet");
        }
        this.status = newStatus;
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

    public String getAnswerType() {
        return answerType;
    }

    public String getConfidence() {
        return confidence;
    }

    public String getAnsweredBy() {
        return answeredBy;
    }

    public LocalDateTime getAnsweredAt() {
        return answeredAt;
    }

    public String getWarnings() {
        return warnings;
    }

    public long getVersion() {
        return version;
    }

    public Long getAssigneeId() {
        return assigneeId;
    }

    public void assignTo(Long userId) {
        this.assigneeId = userId;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
