package com.trustdesk.api.questionnaire;

import org.hibernate.annotations.Filter;

import com.trustdesk.api.tenant.TenantScopedEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Một trích dẫn đã được kiểm tra, gắn với câu trả lời của một câu hỏi. */
@Entity
@Table(name = "answer_citations")
@Filter(name = TenantScopedEntity.TENANT_FILTER)
public class AnswerCitation extends TenantScopedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "question_id", nullable = false, updatable = false)
    private Long questionId;

    @Column(nullable = false)
    private int position;

    /** Null nếu tài liệu nguồn đã bị xoá sau khi trả lời. */
    @Column(name = "chunk_id")
    private Long chunkId;

    @Column(name = "document_title", nullable = false)
    private String documentTitle;

    @Column(nullable = false, length = 500)
    private String heading;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String quote;

    @Column(name = "page_start")
    private Integer pageStart;

    @Column(name = "page_end")
    private Integer pageEnd;

    protected AnswerCitation() {
    }

    public AnswerCitation(Long questionId, int position, Long chunkId, String documentTitle, String heading,
                          String quote, Integer pageStart, Integer pageEnd) {
        this.questionId = questionId;
        this.position = position;
        this.chunkId = chunkId;
        this.documentTitle = documentTitle == null ? "" : truncate(documentTitle, 255);
        this.heading = heading == null ? "" : truncate(heading, 500);
        this.quote = quote;
        this.pageStart = pageStart;
        this.pageEnd = pageEnd;
    }

    private static String truncate(String value, int max) {
        return value.length() > max ? value.substring(0, max) : value;
    }

    public Long getId() {
        return id;
    }

    public Long getQuestionId() {
        return questionId;
    }

    public int getPosition() {
        return position;
    }

    public Long getChunkId() {
        return chunkId;
    }

    public String getDocumentTitle() {
        return documentTitle;
    }

    public String getHeading() {
        return heading;
    }

    public String getQuote() {
        return quote;
    }

    public Integer getPageStart() {
        return pageStart;
    }

    public Integer getPageEnd() {
        return pageEnd;
    }
}
