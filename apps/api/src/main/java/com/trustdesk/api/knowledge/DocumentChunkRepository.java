package com.trustdesk.api.knowledge;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DocumentChunkRepository extends JpaRepository<DocumentChunk, Long> {

    List<DocumentChunk> findAllByDocumentIdOrderByChunkIndex(Long documentId);
}
