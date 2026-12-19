package com.trustdesk.api.library;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class QuestionNormalizerTest {

    private static final String BASE = "is mfa required for administrative access";

    @ParameterizedTest
    @ValueSource(strings = {
        "Is MFA required for administrative access?",
        "1.1 Is MFA required for administrative access?",
        "2.3.4) Is MFA required for administrative access",
        "Q12: is MFA required for administrative access",
        "#5 - Is MFA required for administrative access.",
        "No. 3 Is MFA required for administrative access?",
        "AC-2.1 Is MFA required for administrative access?",
        "TPRM-04. Is MFA required for administrative access?",
        "GOV-01. IS MFA REQUIRED FOR ADMINISTRATIVE ACCESS?",
        "  Is   MFA required\tfor administrative access ?  ",
        "IS MFA REQUIRED FOR ADMINISTRATIVE ACCESS?",
    })
    void numberingCaseSpacingAndPunctuationDoNotMatter(String question) {
        assertThat(QuestionNormalizer.normalize(question)).isEqualTo(BASE);
        assertThat(QuestionNormalizer.hash(question)).isEqualTo(QuestionNormalizer.hash(BASE));
    }

    @Test
    void numbersThatArePartOfTheQuestionAreKept() {
        assertThat(QuestionNormalizer.normalize("24 hours or less?")).isEqualTo("24 hours or less");
        assertThat(QuestionNormalizer.normalize("2FA required?")).isEqualTo("2fa required");
    }

    @Test
    void differentQuestionsGetDifferentHashes() {
        assertThat(QuestionNormalizer.hash("Is MFA required for administrative access?"))
            .isNotEqualTo(QuestionNormalizer.hash("Is MFA required for all users?"));
        assertThat(QuestionNormalizer.hash("Is TLS 1.2 used?")).isNotEqualTo(QuestionNormalizer.hash("Is TLS 1.3 used?"));
    }

    @Test
    void hashIsSha256Hex() {
        assertThat(QuestionNormalizer.hash("anything")).hasSize(64).matches("[0-9a-f]+");
    }
}
