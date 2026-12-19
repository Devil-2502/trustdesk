package com.trustdesk.api.claims;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

import com.trustdesk.api.answering.AnswerType;
import com.trustdesk.api.answering.Confidence;
import com.trustdesk.api.answering.VerifiedDraft;
import com.trustdesk.api.questionnaire.QuestionStatus;

class ClaimsPolicyTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 19);
    private static final String SOC2_QUESTION = "Do you have a SOC 2 Type II report?";

    @Test
    void frameworksAreDetectedInCommonSpellings() {
        assertThat(Framework.detect("Do you have a SOC 2 Type II report?")).contains(Framework.SOC2);
        assertThat(Framework.detect("SOC2 attestation?")).contains(Framework.SOC2);
        assertThat(Framework.detect("Do you hold an ISO/IEC 27001 certification?")).contains(Framework.ISO27001);
        assertThat(Framework.detect("ISO 27001 certified?")).contains(Framework.ISO27001);
        assertThat(Framework.detect("Are you PCI-DSS compliant?")).contains(Framework.PCI_DSS);
        assertThat(Framework.detect("Is MFA required?")).isEmpty();
        assertThat(Framework.detect("Do you follow ISO 9001?")).isEmpty();
    }

    @Test
    void questionsNotAboutCertificationsAreUntouched() {
        VerifiedDraft draft = highConfidenceYes();

        assertThat(ClaimsPolicy.apply("Is MFA required?", draft, none(), TODAY)).isSameAs(draft);
    }

    @Test
    void yesWithAValidClaimStaysHighConfidence() {
        Claim claim = new Claim(Framework.SOC2, true, TODAY.plusMonths(3), "Report Jan-Jun 2026");
        VerifiedDraft draft = highConfidenceYes();

        assertThat(ClaimsPolicy.apply(SOC2_QUESTION, draft, of(claim), TODAY)).isSameAs(draft);
    }

    @Test
    void yesWithAnExpiredClaimNeedsReview() {
        // Đúng tình huống của policy mẫu: báo cáo kỳ 1/2025 - 6/2025, hết hiệu lực sau 12 tháng
        Claim claim = new Claim(Framework.SOC2, true, LocalDate.of(2026, 6, 30), "Report Jan-Jun 2025");

        VerifiedDraft result = ClaimsPolicy.apply(SOC2_QUESTION, highConfidenceYes(), of(claim), TODAY);

        assertThat(result.confidence()).isEqualTo(Confidence.LOW);
        assertThat(result.status()).isEqualTo(QuestionStatus.NEEDS_REVIEW);
        assertThat(result.warnings()).contains("SOC 2 evidence expired on 2026-06-30");
        assertThat(result.answer()).isEqualTo("Yes."); // không tự sửa câu trả lời, chỉ chặn và cảnh báo
    }

    @Test
    void yesWithoutAnyClaimOnFileNeedsReview() {
        VerifiedDraft result = ClaimsPolicy.apply(SOC2_QUESTION, highConfidenceYes(), none(), TODAY);

        assertThat(result.confidence()).isEqualTo(Confidence.LOW);
        assertThat(result.status()).isEqualTo(QuestionStatus.NEEDS_REVIEW);
        assertThat(result.warnings()).singleElement().asString().contains("No SOC 2 claim on file");
    }

    @Test
    void yesWhenClaimsSayNotHeldNeedsReview() {
        Claim claim = new Claim(Framework.ISO27001, false, null, null);

        VerifiedDraft result = ClaimsPolicy.apply("Are you ISO 27001 certified?", highConfidenceYes(), of(claim),
            TODAY);

        assertThat(result.warnings()).contains("Claims say we do not hold ISO/IEC 27001");
        assertThat(result.status()).isEqualTo(QuestionStatus.NEEDS_REVIEW);
    }

    @Test
    void yesWithAClaimWithoutExpiryIsCappedAtMedium() {
        Claim claim = new Claim(Framework.SOC2, true, null, null);

        VerifiedDraft result = ClaimsPolicy.apply(SOC2_QUESTION, highConfidenceYes(), of(claim), TODAY);

        assertThat(result.confidence()).isEqualTo(Confidence.MEDIUM);
        assertThat(result.warnings()).contains("SOC 2 claim has no expiry date");
    }

    @Test
    void claimExpiringTodayIsStillValid() {
        Claim claim = new Claim(Framework.SOC2, true, TODAY, null);

        assertThat(claim.isValidOn(TODAY)).isTrue();
        assertThat(claim.isValidOn(TODAY.plusDays(1))).isFalse();
    }

    @Test
    void noWhileHoldingAValidCertificationIsFlagged() {
        Claim claim = new Claim(Framework.ISO27001, true, TODAY.plusYears(1), "Certificate #123");
        VerifiedDraft no = new VerifiedDraft("No.", AnswerType.NO, Confidence.HIGH, QuestionStatus.DRAFT,
            List.of(), List.of(), List.of(), "m");

        VerifiedDraft result = ClaimsPolicy.apply("ISO 27001 certified?", no, of(claim), TODAY);

        assertThat(result.status()).isEqualTo(QuestionStatus.NEEDS_REVIEW);
        assertThat(result.warnings()).singleElement().asString().contains("but the draft does not say Yes");
    }

    @Test
    void existingWarningsAndLowerConfidenceAreKept() {
        VerifiedDraft partial = new VerifiedDraft("Partly.", AnswerType.PARTIAL, Confidence.MEDIUM,
            QuestionStatus.NEEDS_REVIEW, List.of(), List.of(), List.of("The sources only partly answer the question"),
            "m");
        Claim claim = new Claim(Framework.SOC2, true, null, null);

        VerifiedDraft result = ClaimsPolicy.apply(SOC2_QUESTION, partial, of(claim), TODAY);

        assertThat(result.confidence()).isEqualTo(Confidence.MEDIUM);
        assertThat(result.warnings()).hasSize(2);
    }

    private static VerifiedDraft highConfidenceYes() {
        return new VerifiedDraft("Yes.", AnswerType.YES, Confidence.HIGH, QuestionStatus.DRAFT, List.of(), List.of(),
            List.of(), "m");
    }

    private static Function<Framework, Optional<Claim>> of(Claim claim) {
        return f -> f == claim.getFramework() ? Optional.of(claim) : Optional.empty();
    }

    private static Function<Framework, Optional<Claim>> none() {
        return f -> Optional.empty();
    }
}
