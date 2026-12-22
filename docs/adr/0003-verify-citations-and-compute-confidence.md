# 0003. The system, not the model, verifies citations and decides confidence

**Status:** Accepted (v0.4)

## Context

A wrong "Yes" on a security questionnaire becomes a contractual statement. LLMs can cite passages that do not
say what they claim, invent quotes, or sound sure about things the policies never mention. Asking the model for
its own confidence does not fix this: it is the same model grading itself.

## Decision

The model returns structured JSON (answer type, answer, citations with a source id and a verbatim quote).
`AnswerVerifier` then checks every citation in code: the source must be one of the passages actually given to
the model, and the quote must appear verbatim in that passage after whitespace and quote normalization
(minimum length 12 characters). Failing citations are removed and reported. Confidence is **computed**:
HIGH only for a Yes/No backed by at least one verified citation; partial answers, removed citations or
"not enough information" become LOW and go to review. Certification answers are additionally gated by the
claims table (an expired SOC 2 report blocks a high-confidence "Yes").

## Consequences

- Every answer a reviewer sees can be traced to an exact sentence in a policy, highlighted in the UI.
- The eval measures the guard directly: on 50 CAIQ-style questions, 0 Yes/No answers without a verified
  citation, and "not enough information" on 6/6 questions the policies do not cover (`docs/answer-eval.md`).
- Some correct answers are downgraded when the model paraphrases instead of quoting; they go to review rather
  than being accepted. That is the intended trade-off: false "needs review" is cheap, false "Yes" is not.

## Alternatives considered

- **Model self-reported confidence:** not independent of the error it is supposed to catch.
- **A second LLM as judge:** costs another call per answer and is itself unverified; string checks are free and
  deterministic.
