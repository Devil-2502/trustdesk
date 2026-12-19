package com.trustdesk.api.answering;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.trustdesk.api.docservice.DocServiceClient;
import com.trustdesk.api.docservice.DraftResult;
import com.trustdesk.api.docservice.DraftSource;
import com.trustdesk.api.questionnaire.Question;
import com.trustdesk.api.questionnaire.QuestionNotFoundException;
import com.trustdesk.api.questionnaire.QuestionRepository;
import com.trustdesk.api.questionnaire.QuestionnaireNotFoundException;
import com.trustdesk.api.questionnaire.QuestionnaireRepository;
import com.trustdesk.api.retrieval.RetrievalService;
import com.trustdesk.api.retrieval.RetrievedChunk;
import com.trustdesk.api.retrieval.SearchResponse;
import com.trustdesk.api.tenant.TenantContext;

/**
 * Soạn nháp câu trả lời cho một câu hỏi: truy xuất 6 đoạn liên quan, nhờ LLM viết, rồi kiểm tra trích dẫn.
 *
 * Bản nháp chưa được lưu: người dùng xem trước, việc lưu kèm trích dẫn làm ở bước tiếp theo.
 */
@Service
public class AnswerDraftService {

    private final QuestionnaireRepository questionnaires;
    private final QuestionRepository questions;
    private final RetrievalService retrieval;
    private final DocServiceClient docService;
    private final AnswerVerifier verifier;
    private final TransactionTemplate readOnly;

    public AnswerDraftService(QuestionnaireRepository questionnaires, QuestionRepository questions,
                              RetrievalService retrieval, DocServiceClient docService, AnswerVerifier verifier,
                              PlatformTransactionManager transactionManager) {
        this.questionnaires = questionnaires;
        this.questions = questions;
        this.retrieval = retrieval;
        this.docService = docService;
        this.verifier = verifier;
        this.readOnly = new TransactionTemplate(transactionManager);
        this.readOnly.setReadOnly(true);
    }

    public VerifiedDraft draft(Long questionnaireId, Long questionId) {
        String questionText = readOnly.execute(status -> loadQuestion(questionnaireId, questionId).getText());

        SearchResponse search = retrieval.search(questionText, RetrievalService.DEFAULT_LIMIT);
        List<RetrievedChunk> sources = search.results();
        if (sources.isEmpty()) {
            // Kho kiến thức trống hoặc không có gì liên quan: không tốn một lần gọi LLM
            return verifier.verify(new DraftResult(null,
                "The knowledge base has no information about this question.", "NOT_ENOUGH_INFORMATION",
                List.of()), sources);
        }

        DraftResult draft = docService.draft(questionText, sources.stream()
            .map(c -> new DraftSource(c.chunkId(), c.heading(), c.text()))
            .toList());
        return verifier.verify(draft, sources);
    }

    private Question loadQuestion(Long questionnaireId, Long questionId) {
        Long tenantId = TenantContext.requireTenantId();
        questionnaires.findVisibleById(questionnaireId)
            .filter(q -> q.getTenantId().equals(tenantId))
            .orElseThrow(() -> new QuestionnaireNotFoundException(questionnaireId));
        return questions.findVisible(questionId, questionnaireId)
            .filter(q -> q.getTenantId().equals(tenantId))
            .orElseThrow(() -> new QuestionNotFoundException(questionId));
    }
}
