package com.trustdesk.api.questionnaire;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface QuestionRepository extends JpaRepository<Question, Long> {

    List<Question> findAllByQuestionnaireIdOrderByRowIndex(Long questionnaireId);

    long countByQuestionnaireId(Long questionnaireId);

    /** JPQL thay vì findById, để tenant filter có tác dụng (filter không áp dụng cho find theo id). */
    @Query("select q from Question q where q.id = :id and q.questionnaire.id = :questionnaireId")
    Optional<Question> findVisible(Long id, Long questionnaireId);

    /** JPQL để tenant filter có tác dụng. */
    @Query("select q from Question q where q.id = :id")
    Optional<Question> findVisibleById(Long id);

    // Hàng đợi review. Thứ tự (questionnaire mới nhất trước, rồi theo dòng) khớp index
    // idx_questions_queue_status (tenant_id, status, questionnaire_id, row_index) trong V7.

    @Query(value = """
        select q from Question q join fetch q.questionnaire
        where q.status in :statuses
        order by q.questionnaire.id desc, q.rowIndex
        """, countQuery = "select count(q) from Question q where q.status in :statuses")
    Page<Question> findQueue(Collection<QuestionStatus> statuses, Pageable pageable);

    @Query(value = """
        select q from Question q join fetch q.questionnaire
        where q.status in :statuses and q.assigneeId is null
        order by q.questionnaire.id desc, q.rowIndex
        """, countQuery = "select count(q) from Question q where q.status in :statuses and q.assigneeId is null")
    Page<Question> findQueueUnassigned(Collection<QuestionStatus> statuses, Pageable pageable);

    @Query(value = """
        select q from Question q join fetch q.questionnaire
        where q.status in :statuses and q.assigneeId = :userId
        order by q.questionnaire.id desc, q.rowIndex
        """, countQuery = "select count(q) from Question q where q.status in :statuses and q.assigneeId = :userId")
    Page<Question> findQueueAssignedTo(Long userId, Collection<QuestionStatus> statuses, Pageable pageable);

    /** Bỏ giao mọi câu của một người khi họ rời công ty. Lệnh UPDATE hàng loạt: phải truyền tenantId. */
    @Modifying(flushAutomatically = true)
    @Query("update Question q set q.assigneeId = null where q.tenantId = :tenantId and q.assigneeId = :userId")
    int unassignAll(Long tenantId, Long userId);

    /**
     * Xóa câu hỏi cũ trước khi import lại. Chỉ gọi sau khi đã kiểm tra questionnaire
     * thuộc tenant hiện tại, vì Hibernate filter không áp dụng cho lệnh DELETE hàng loạt.
     */
    @Modifying(flushAutomatically = true)
    @Query("delete from Question q where q.questionnaire.id = :questionnaireId")
    int deleteAllByQuestionnaireId(Long questionnaireId);
}
