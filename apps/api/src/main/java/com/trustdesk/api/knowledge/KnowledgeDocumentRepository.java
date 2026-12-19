package com.trustdesk.api.knowledge;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface KnowledgeDocumentRepository extends JpaRepository<KnowledgeDocument, Long> {

    List<KnowledgeDocument> findAllByOrderByIdDesc();

    /** JPQL thay vì findById để tenant filter có tác dụng (xem QuestionnaireRepository). */
    @Query("select d from KnowledgeDocument d where d.id = :id")
    Optional<KnowledgeDocument> findVisibleById(Long id);
}
