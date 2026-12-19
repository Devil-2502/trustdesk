package com.trustdesk.api.answering;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.trustdesk.api.docservice.DraftCitation;
import com.trustdesk.api.docservice.DraftResult;
import com.trustdesk.api.questionnaire.QuestionStatus;
import com.trustdesk.api.retrieval.RetrievedChunk;

class AnswerVerifierTest {

    private final AnswerVerifier verifier = new AnswerVerifier();

    private static final RetrievedChunk AUTH = chunk(10L, "Access Control Policy > 3. Authentication", """
        - Single sign-on through our identity provider is mandatory for all internal tools.

        - Multi-factor authentication (MFA) is required for all employees on every system, and always for \
        administrative access. Phishing-resistant methods (FIDO2 security keys) are mandatory for administrators.""");

    private static final RetrievedChunk REVIEWS = chunk(11L, "Access Control Policy > 5. Access reviews",
        "System owners review all user access to production systems and customer data every quarter.");

    private static final List<RetrievedChunk> RETRIEVED = List.of(AUTH, REVIEWS);

    @Test
    void exactQuotesFromRetrievedChunksAreVerifiedWithHighConfidence() {
        VerifiedDraft result = verify("YES",
            new DraftCitation(10, "Phishing-resistant methods (FIDO2 security keys) are mandatory for administrators."));

        assertThat(result.citations()).singleElement().satisfies(c -> {
            assertThat(c.chunkId()).isEqualTo(10L);
            assertThat(c.documentTitle()).isEqualTo("Access Control Policy");
            assertThat(c.heading()).isEqualTo("Access Control Policy > 3. Authentication");
        });
        assertThat(result.rejectedCitations()).isEmpty();
        assertThat(result.confidence()).isEqualTo(Confidence.HIGH);
        assertThat(result.status()).isEqualTo(QuestionStatus.DRAFT);
        assertThat(result.warnings()).isEmpty();
    }

    @Test
    void harmlessDifferencesAreIgnored() {
        // Khác hoa/thường, khoảng trắng xuống dòng, thiếu dấu chấm cuối, có ký hiệu đầu dòng
        VerifiedDraft result = verify("YES",
            new DraftCitation(10, "- multi-factor authentication (MFA) is required for all employees\n on every system"));

        assertThat(result.citations()).hasSize(1);
        assertThat(result.confidence()).isEqualTo(Confidence.HIGH);
    }

    @Test
    void curlyQuotesAndDashesMatchStraightOnes() {
        RetrievedChunk chunk = chunk(12L, "Policy", "Customer data is never copied to \"non-production\" environments.");

        VerifiedDraft result = verifier.verify(draft("YES",
            new DraftCitation(12, "never copied to \u201Cnon\u2013production\u201D environments")), List.of(chunk));

        assertThat(result.citations()).hasSize(1);
    }

    @Test
    void citationToAChunkThatWasNotRetrievedIsRejected() {
        VerifiedDraft result = verify("YES",
            new DraftCitation(999, "MFA is required for all employees on every system"));

        assertThat(result.citations()).isEmpty();
        assertThat(result.rejectedCitations()).singleElement()
            .satisfies(r -> assertThat(r.reason()).contains("not among the retrieved sources"));
        assertThat(result.confidence()).isEqualTo(Confidence.LOW);
        assertThat(result.status()).isEqualTo(QuestionStatus.NEEDS_REVIEW);
        assertThat(result.warnings()).contains("The answer has no verified citation");
    }

    @Test
    void fabricatedQuoteIsRejectedEvenWhenTheChunkIsReal() {
        // Câu này nghe hợp lý nhưng không có trong policy: AI bịa
        VerifiedDraft result = verify("YES",
            new DraftCitation(10, "MFA is enforced with hardware tokens for all contractors."));

        assertThat(result.citations()).isEmpty();
        assertThat(result.rejectedCitations()).singleElement()
            .satisfies(r -> assertThat(r.reason()).isEqualTo("Quote does not appear in the source text"));
        assertThat(result.status()).isEqualTo(QuestionStatus.NEEDS_REVIEW);
    }

    @Test
    void paraphrasedQuoteIsRejected() {
        VerifiedDraft result = verify("YES",
            new DraftCitation(11, "Access to production is reviewed quarterly by system owners."));

        assertThat(result.citations()).isEmpty();
        assertThat(result.rejectedCitations()).hasSize(1);
    }

    @Test
    void quotesTooShortToProveAnythingAreRejected() {
        VerifiedDraft result = verify("YES", new DraftCitation(10, "MFA"));

        assertThat(result.rejectedCitations()).singleElement()
            .satisfies(r -> assertThat(r.reason()).contains("too short"));
    }

    @Test
    void oneGoodAndOneBadCitationGivesMediumConfidenceAndNeedsReview() {
        VerifiedDraft result = verify("YES",
            new DraftCitation(11, "review all user access to production systems and customer data every quarter"),
            new DraftCitation(11, "Access reviews are fully automated."));

        assertThat(result.citations()).hasSize(1);
        assertThat(result.rejectedCitations()).hasSize(1);
        assertThat(result.confidence()).isEqualTo(Confidence.MEDIUM);
        assertThat(result.status()).isEqualTo(QuestionStatus.NEEDS_REVIEW);
        assertThat(result.warnings()).contains("1 citation(s) could not be verified and were removed");
    }

    @Test
    void partialAnswersNeedReview() {
        VerifiedDraft result = verify("PARTIAL",
            new DraftCitation(10, "Multi-factor authentication (MFA) is required for all employees on every system"));

        assertThat(result.confidence()).isEqualTo(Confidence.MEDIUM);
        assertThat(result.status()).isEqualTo(QuestionStatus.NEEDS_REVIEW);
        assertThat(result.warnings()).contains("The sources only partly answer the question");
    }

    @Test
    void notEnoughInformationNeedsReviewWithLowConfidence() {
        VerifiedDraft result = verify("NOT_ENOUGH_INFORMATION");

        assertThat(result.answerType()).isEqualTo(AnswerType.NOT_ENOUGH_INFORMATION);
        assertThat(result.confidence()).isEqualTo(Confidence.LOW);
        assertThat(result.status()).isEqualTo(QuestionStatus.NEEDS_REVIEW);
        assertThat(result.warnings()).contains("The knowledge base does not answer this question");
    }

    @Test
    void yesWithoutAnyCitationIsNotTrusted() {
        VerifiedDraft result = verify("YES");

        assertThat(result.confidence()).isEqualTo(Confidence.LOW);
        assertThat(result.status()).isEqualTo(QuestionStatus.NEEDS_REVIEW);
    }

    @Test
    void duplicateCitationsAreCollapsedAndUnknownAnswerTypesAreTreatedAsNoInformation() {
        DraftCitation citation = new DraftCitation(11, "every quarter and the review is recorded");
        VerifiedDraft duplicates = verify("YES",
            new DraftCitation(11, "System owners review all user access"),
            new DraftCitation(11, "system owners review all user access."));
        assertThat(duplicates.citations()).hasSize(1);

        VerifiedDraft unknown = verifier.verify(new DraftResult("m", "Maybe", "MAYBE", List.of(citation)), RETRIEVED);
        assertThat(unknown.answerType()).isEqualTo(AnswerType.NOT_ENOUGH_INFORMATION);
    }

    private VerifiedDraft verify(String type, DraftCitation... citations) {
        return verifier.verify(draft(type, citations), RETRIEVED);
    }

    private static DraftResult draft(String type, DraftCitation... citations) {
        return new DraftResult("test-model", "Answer.", type, List.of(citations));
    }

    private static RetrievedChunk chunk(Long id, String heading, String text) {
        String title = heading.split(" > ")[0];
        return new RetrievedChunk(id, 1L, title, heading, text, null, null, 0.03, 1, 1);
    }
}
