package com.trustdesk.api.knowledge;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface DocumentChunkRepository extends JpaRepository<DocumentChunk, Long> {

    List<DocumentChunk> findAllByDocumentIdOrderByChunkIndex(Long documentId);

    /** JPQL để tenant filter có tác dụng. */
    @Query("select c from DocumentChunk c where c.id = :id")
    Optional<DocumentChunk> findVisibleById(Long id);
}
