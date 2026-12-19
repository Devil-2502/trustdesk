package com.trustdesk.api.knowledge;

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

/** Một tài liệu trong kho kiến thức của tenant: policy, báo cáo SOC 2, câu trả lời cũ... */
@Entity
@Table(name = "documents")
@Filter(name = TenantScopedEntity.TENANT_FILTER)
public class KnowledgeDocument extends TenantScopedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String title;

    @Column(name = "original_filename", nullable = false)
    private String originalFilename;

    @Column(nullable = false, length = 20)
    private String format;

    @Column(name = "storage_key", nullable = false)
    private String storageKey;

    @Column(name = "chunk_count", nullable = false)
    private int chunkCount;

    @Column(name = "embedding_model", length = 100)
    private String embeddingModel;

    @Column(name = "embedding_error", length = 500)
    private String embeddingError;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected KnowledgeDocument() {
    }

    public KnowledgeDocument(String title, String originalFilename, String format, String storageKey, int chunkCount) {
        this.title = title;
        this.originalFilename = originalFilename;
        this.format = format;
        this.storageKey = storageKey;
        this.chunkCount = chunkCount;
    }

    public void markEmbedded(String model) {
        this.embeddingModel = model;
        this.embeddingError = null;
    }

    public void markEmbeddingFailed(String error) {
        this.embeddingModel = null;
        this.embeddingError = error.length() > 500 ? error.substring(0, 500) : error;
    }

    public Long getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public String getOriginalFilename() {
        return originalFilename;
    }

    public String getFormat() {
        return format;
    }

    public String getStorageKey() {
        return storageKey;
    }

    public int getChunkCount() {
        return chunkCount;
    }

    public String getEmbeddingModel() {
        return embeddingModel;
    }

    public String getEmbeddingError() {
        return embeddingError;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
