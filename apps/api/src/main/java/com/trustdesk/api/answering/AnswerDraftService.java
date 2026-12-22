package com.trustdesk.api.answering;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.trustdesk.api.demo.DemoLimits;
import com.trustdesk.api.claims.ClaimRepository;
import com.trustdesk.api.claims.ClaimsPolicy;
import com.trustdesk.api.docservice.DocServiceClient;
import com.trustdesk.api.docservice.DraftResult;
import com.trustdesk.api.docservice.DraftSource;
import com.trustdesk.api.library.AnswerLibrary;
import com.trustdesk.api.library.CitationSnapshot;
import com.trustdesk.api.library.LibraryHit;
import com.trustdesk.api.questionnaire.AnswerCitation;
import com.trustdesk.api.questionnaire.AnswerCitationRepository;
import com.trustdesk.api.questionnaire.InvalidAnswerStateException;
import com.trustdesk.api.questionnaire.Question;
import com.trustdesk.api.questionnaire.QuestionNotFoundException;
import com.trustdesk.api.questionnaire.QuestionRepository;
import com.trustdesk.api.questionnaire.QuestionStatus;
import com.trustdesk.api.questionnaire.QuestionnaireNotFoundException;
import com.trustdesk.api.questionnaire.QuestionnaireRepository;
import com.trustdesk.api.retrieval.RetrievalService;
import com.trustdesk.api.team.Permissions;
import com.trustdesk.api.retrieval.RetrievedChunk;
import com.trustdesk.api.tenant.TenantContext;

/**
 * Soạn và lưu câu trả lời cho một câu hỏi.
 *
 * 1. Có trong kho câu trả lời đã duyệt? Dùng lại, không gọi LLM.
 * 2. Không có: truy xuất 6 đoạn liên quan -> LLM viết -> kiểm tra trích dẫn.
 * 3. Cả hai đường đều qua quy tắc claims (chứng nhận hết hạn vẫn bị chặn, kể cả câu lấy từ kho), rồi lưu.
 *
 * Gọi LLM nằm ngoài transaction: không giữ kết nối database trong lúc chờ mạng.
 */
@Service
public class AnswerDraftService {

    public static final String LIBRARY_MODEL = "approved-answer-library";

    private final QuestionnaireRepository questionnaires;
    private final QuestionRepository questions;
    private final AnswerCitationRepository citations;
    private final ClaimRepository claims;
    private final AnswerUsageRepository usage;
    private final AnswerLibrary library;
    private final RetrievalService retrieval;
    private final DocServiceClient docService;
    private final AnswerVerifier verifier;
    private final Permissions permissions;
    private final LlmThrottle throttle;
    private final DemoLimits demoLimits;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public AnswerDraftService(QuestionnaireRepository questionnaires, QuestionRepository questions,
                              AnswerCitationRepository citations, ClaimRepository claims, AnswerUsageRepository usage,
                              AnswerLibrary library, RetrievalService retrieval, DocServiceClient docService,
                              AnswerVerifier verifier, Permissions permissions, LlmThrottle throttle,
                              DemoLimits demoLimits, Clock clock,
                              PlatformTransactionManager transactionManager) {
        this.questionnaires = questionnaires;
        this.questions = questions;
        this.citations = citations;
        this.claims = claims;
        this.usage = usage;
        this.library = library;
        this.retrieval = retrieval;
        this.docService = docService;
        this.verifier = verifier;
        this.permissions = permissions;
        this.throttle = throttle;
        this.demoLimits = demoLimits;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    public VerifiedDraft draft(Long questionnaireId, Long questionId) {
        permissions.requireCanAnswer();
        return generate(questionnaireId, questionId, DraftHook.NONE);
    }

    /**
     * Soạn và lưu, không kiểm tra quyền: job chạy nền đã kiểm tra lúc người dùng tạo job.
     *
     * @param hook {@link DraftHook#afterSave} chạy trong transaction lưu câu trả lời
     */
    public VerifiedDraft generate(Long questionnaireId, Long questionId, DraftHook hook) {
        // 1. Đọc câu hỏi; câu đã duyệt thì dừng luôn
        String questionText = transaction.execute(status -> {
            Question question = loadQuestion(questionnaireId, questionId);
            requireNotApproved(question);
            hook.check(question);
            return question.getText();
        });

        // 2. Kho đã duyệt trước, LLM sau
        Optional<LibraryHit> hit = library.find(questionText);
        VerifiedDraft verified;
        AnswerUsage usageRow;
        if (hit.isPresent()) {
            verified = fromLibrary(hit.get());
            usageRow = new AnswerUsage(questionnaireId, questionId, AnswerUsage.LIBRARY, null, null, null);
        } else {
            List<RetrievedChunk> sources = retrieval.search(questionText, RetrievalService.DEFAULT_LIMIT).results();
            if (sources.isEmpty()) {
                // Kho kiến thức trống hoặc không có gì liên quan: không gọi LLM
                verified = verifier.verify(new DraftResult(null,
                    "The knowledge base has no information about this question.", "NOT_ENOUGH_INFORMATION",
                    List.of()), sources);
                usageRow = null;
            } else {
                demoLimits.beforeLlmCall(TenantContext.requireTenantId()); // bản demo: hạn mức lượt gọi AI
                throttle.acquire();
                DraftResult draft = docService.draft(questionText, sources.stream()
                    .map(c -> new DraftSource(c.chunkId(), c.heading(), c.text()))
                    .toList());
                verified = verifier.verify(draft, sources);
                usageRow = new AnswerUsage(questionnaireId, questionId, AnswerUsage.LLM, draft.model(),
                    draft.promptTokens(), draft.outputTokens());
            }
        }

        // 3. Quy tắc claims, rồi lưu
        final VerifiedDraft beforeClaims = verified;
        return transaction.execute(status -> {
            VerifiedDraft result = ClaimsPolicy.apply(questionText, beforeClaims, claims::findVisible,
                LocalDate.now(clock));
            Question question = loadQuestion(questionnaireId, questionId);
            requireNotApproved(question); // có thể vừa được duyệt trong lúc chờ LLM
            hook.check(question);
            if (hit.isPresent()) {
                question.applyLibraryAnswer(result.answer(), result.answerType().name(), result.confidence().name(),
                    result.status(), result.warnings());
                library.markReused(hit.get().id());
            } else {
                question.applyAiDraft(result.answer(), result.answerType().name(), result.confidence().name(),
                    result.status(), result.warnings());
            }
            if (usageRow != null) {
                usage.save(usageRow);
            }

            citations.deleteAllByQuestionId(question.getId());
            List<AnswerCitation> rows = new ArrayList<>();
            for (int i = 0; i < result.citations().size(); i++) {
                VerifiedCitation c = result.citations().get(i);
                rows.add(new AnswerCitation(question.getId(), i, c.chunkId(), c.documentTitle(), c.heading(),
                    c.quote(), c.pageStart(), c.pageEnd()));
            }
            citations.saveAll(rows);
            hook.afterSave(result);
            return result;
        });
    }

    public UsageResponse usage(Long questionnaireId) {
        return transaction.execute(status -> {
            questionnaires.findVisibleById(questionnaireId)
                .filter(q -> q.getTenantId().equals(TenantContext.requireTenantId()))
                .orElseThrow(() -> new QuestionnaireNotFoundException(questionnaireId));
            return UsageResponse.of(
                usage.countByQuestionnaireIdAndSource(questionnaireId, AnswerUsage.LLM),
                usage.countByQuestionnaireIdAndSource(questionnaireId, AnswerUsage.LIBRARY),
                usage.sumPromptTokens(questionnaireId).longValue(),
                usage.sumOutputTokens(questionnaireId).longValue());
        });
    }

    /** Câu trả lời đã được người duyệt: tin cậy cao, vẫn ở trạng thái DRAFT để người dùng xác nhận lại. */
    private static VerifiedDraft fromLibrary(LibraryHit hit) {
        List<VerifiedCitation> cited = new ArrayList<>();
        for (CitationSnapshot c : hit.citations()) {
            cited.add(new VerifiedCitation(c.chunkId(), null, c.documentTitle(), c.heading(), c.quote(),
                c.pageStart(), c.pageEnd()));
        }
        AnswerType type = AnswerType.parse(hit.answerType());
        boolean affirmative = type != AnswerType.NOT_ENOUGH_INFORMATION;
        return new VerifiedDraft(hit.answer(), type, affirmative ? Confidence.HIGH : Confidence.LOW,
            affirmative ? QuestionStatus.DRAFT : QuestionStatus.NEEDS_REVIEW, cited, List.of(), List.of(),
            LIBRARY_MODEL);
    }

    private static void requireNotApproved(Question question) {
        if (question.getStatus() == QuestionStatus.APPROVED) {
            throw new InvalidAnswerStateException("This answer is approved; reopen it before drafting again");
        }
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
