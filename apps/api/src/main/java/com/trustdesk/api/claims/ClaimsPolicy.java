package com.trustdesk.api.claims;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import com.trustdesk.api.answering.AnswerType;
import com.trustdesk.api.answering.Confidence;
import com.trustdesk.api.answering.VerifiedDraft;
import com.trustdesk.api.questionnaire.QuestionStatus;

/**
 * Câu hỏi về chứng nhận (SOC 2, ISO 27001, PCI DSS) là nơi trả lời sai gây hậu quả lớn nhất:
 * nói "Yes" khi chứng chỉ đã hết hạn là một cam kết sai với khách hàng.
 *
 * Policy có thể lỗi thời (ghi một báo cáo đã cũ), nên câu trả lời "Yes" chỉ được giữ ở mức tin cậy cao
 * khi bảng claims có bản ghi còn hạn. Ngược lại, câu trả lời bị hạ độ tin cậy và chuyển cho người xem lại.
 */
public final class ClaimsPolicy {

    private ClaimsPolicy() {
    }

    public static VerifiedDraft apply(String question, VerifiedDraft draft,
                                      Function<Framework, Optional<Claim>> claims, LocalDate today) {
        Optional<Framework> detected = Framework.detect(question);
        if (detected.isEmpty()) {
            return draft;
        }
        Framework framework = detected.get();
        Claim claim = claims.apply(framework).orElse(null);
        String name = framework.displayName();
        AnswerType type = draft.answerType();
        boolean affirmative = type == AnswerType.YES || type == AnswerType.PARTIAL;

        String warning = null;
        Confidence cap = null;
        if (affirmative) {
            if (claim == null) {
                warning = "No " + name + " claim on file: record it under Claims before answering Yes";
                cap = Confidence.LOW;
            } else if (!claim.isHeld()) {
                warning = "Claims say we do not hold " + name;
                cap = Confidence.LOW;
            } else if (claim.getValidUntil() == null) {
                warning = name + " claim has no expiry date";
                cap = Confidence.MEDIUM;
            } else if (claim.getValidUntil().isBefore(today)) {
                warning = name + " evidence expired on " + claim.getValidUntil();
                cap = Confidence.LOW;
            }
        } else if (claim != null && claim.isValidOn(today)) {
            warning = "Claims say we hold " + name + " (valid until " + claim.getValidUntil()
                + ") but the draft does not say Yes";
            cap = Confidence.LOW;
        }

        if (warning == null) {
            return draft;
        }
        List<String> warnings = new ArrayList<>(draft.warnings());
        warnings.add(warning);
        Confidence confidence = draft.confidence().ordinal() < cap.ordinal() ? cap : draft.confidence();
        return new VerifiedDraft(draft.answer(), draft.answerType(), confidence, QuestionStatus.NEEDS_REVIEW,
            draft.citations(), draft.rejectedCitations(), warnings, draft.model());
    }
}
