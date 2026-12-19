package com.trustdesk.api.library;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ApprovedAnswerRepository extends JpaRepository<ApprovedAnswer, Long> {

    /** JPQL để tenant filter có tác dụng; dùng unique index (tenant_id, question_hash). */
    @Query("select a from ApprovedAnswer a where a.questionHash = :hash")
    Optional<ApprovedAnswer> findVisibleByHash(String hash);

    @Query("select a from ApprovedAnswer a where a.id = :id")
    Optional<ApprovedAnswer> findVisibleById(Long id);

    List<ApprovedAnswer> findAllByOrderByApprovedAtDesc();
}
