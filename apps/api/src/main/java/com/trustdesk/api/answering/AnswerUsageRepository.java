package com.trustdesk.api.answering;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface AnswerUsageRepository extends JpaRepository<AnswerUsage, Long> {

    long countByQuestionnaireIdAndSource(Long questionnaireId, String source);

    @Query("select coalesce(sum(u.promptTokens), 0) from AnswerUsage u where u.questionnaireId = :questionnaireId")
    Number sumPromptTokens(Long questionnaireId);

    @Query("select coalesce(sum(u.outputTokens), 0) from AnswerUsage u where u.questionnaireId = :questionnaireId")
    Number sumOutputTokens(Long questionnaireId);
}
