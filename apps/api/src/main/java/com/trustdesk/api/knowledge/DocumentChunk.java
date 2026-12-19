package com.trustdesk.api.knowledge;

import org.hibernate.annotations.Filter;

import com.trustdesk.api.tenant.TenantScopedEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Một đoạn của tài liệu: đơn vị được tìm kiếm và được trích dẫn trong câu trả lời. */
@Entity
@Table(name = "document_chunks")
@Filter(name = TenantScopedEntity.TENANT_FILTER)
public class DocumentChunk extends TenantScopedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "document_id", nullable = false, updatable = false)
    private Long documentId;

    @Column(name = "chunk_index", nullable = false)
    private int chunkIndex;

    @Column(nullable = false, length = 500)
    private String heading;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;

    @Column(name = "token_count", nullable = false)
    private int tokenCount;

    @Column(name = "page_start")
    private Integer pageStart;

    @Column(name = "page_end")
    private Integer pageEnd;

    @Column(length = 8192)
    private byte[] embedding;

    protected DocumentChunk() {
    }

    public DocumentChunk(Long documentId, int chunkIndex, String heading, String content, int tokenCount,
                         Integer pageStart, Integer pageEnd, byte[] embedding) {
        this.documentId = documentId;
        this.chunkIndex = chunkIndex;
        this.heading = heading == null ? "" : truncate(heading, 500);
        this.content = content;
        this.tokenCount = tokenCount;
        this.pageStart = pageStart;
        this.pageEnd = pageEnd;
        this.embedding = embedding;
    }

    private static String truncate(String value, int max) {
        return value.length() > max ? value.substring(0, max) : value;
    }

    public Long getId() {
        return id;
    }

    public Long getDocumentId() {
        return documentId;
    }

    public int getChunkIndex() {
        return chunkIndex;
    }

    public String getHeading() {
        return heading;
    }

    public String getContent() {
        return content;
    }

    public int getTokenCount() {
        return tokenCount;
    }

    public Integer getPageStart() {
        return pageStart;
    }

    public Integer getPageEnd() {
        return pageEnd;
    }

    public byte[] getEmbedding() {
        return embedding;
    }
}
