package com.trustdesk.api.questionnaire;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface QuestionnaireRepository extends JpaRepository<Questionnaire, Long> {

    List<Questionnaire> findAllByOrderByIdDesc();

    /**
     * Dùng thay cho findById.
     *
     * findById đi qua EntityManager.find(), mà Hibernate filter KHÔNG áp dụng cho find theo id.
     * Truy vấn JPQL thì có filter, nên tenant khác sẽ không thấy bản ghi này.
     */
    @Query("select q from Questionnaire q where q.id = :id")
    Optional<Questionnaire> findVisibleById(Long id);
}
