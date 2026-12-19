package com.trustdesk.api.questionnaire;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface AnswerCitationRepository extends JpaRepository<AnswerCitation, Long> {

    List<AnswerCitation> findAllByQuestionIdOrderByPosition(Long questionId);

    /** Mọi trích dẫn của một bảng hỏi trong một truy vấn (tránh N+1 khi liệt kê câu hỏi). */
    @Query("""
        select c from AnswerCitation c
        where c.questionId in (select q.id from Question q where q.questionnaire.id = :questionnaireId)
        order by c.questionId, c.position
        """)
    List<AnswerCitation> findAllForQuestionnaire(Long questionnaireId);

    /** Chỉ gọi sau khi đã kiểm tra câu hỏi thuộc tenant hiện tại (filter không áp dụng cho DELETE hàng loạt). */
    @Modifying(flushAutomatically = true)
    @Query("delete from AnswerCitation c where c.questionId = :questionId")
    int deleteAllByQuestionId(Long questionId);
}
