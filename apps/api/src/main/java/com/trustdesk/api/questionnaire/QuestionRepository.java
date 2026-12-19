package com.trustdesk.api.questionnaire;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface QuestionRepository extends JpaRepository<Question, Long> {

    List<Question> findAllByQuestionnaireIdOrderByRowIndex(Long questionnaireId);

    long countByQuestionnaireId(Long questionnaireId);

    /** JPQL thay vì findById, để tenant filter có tác dụng (filter không áp dụng cho find theo id). */
    @Query("select q from Question q where q.id = :id and q.questionnaire.id = :questionnaireId")
    Optional<Question> findVisible(Long id, Long questionnaireId);

    /**
     * Xóa câu hỏi cũ trước khi import lại. Chỉ gọi sau khi đã kiểm tra questionnaire
     * thuộc tenant hiện tại, vì Hibernate filter không áp dụng cho lệnh DELETE hàng loạt.
     */
    @Modifying(flushAutomatically = true)
    @Query("delete from Question q where q.questionnaire.id = :questionnaireId")
    int deleteAllByQuestionnaireId(Long questionnaireId);
}
