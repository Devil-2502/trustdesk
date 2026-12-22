# 0002. Hybrid retrieval in MySQL instead of a vector database

**Status:** Accepted (v0.3)

## Context

The LLM answers only from the policy passages it is given, so retrieval quality caps answer quality.
Security questions mix exact terms (`SOC 2`, `TLS 1.2`, `AES-256`) with paraphrases (`2FA` vs
`multi-factor authentication`). A typical knowledge base is small: a few hundred chunks per tenant.

## Decision

Keep everything in MySQL. Each chunk stores its text (with a `FULLTEXT` index) and its Gemini embedding
(768 floats, normalized, as `VARBINARY`). A search runs MySQL full-text for the top 20 and a dot-product scan
over the tenant's vectors in Java for the top 20, then merges both rankings with **Reciprocal Rank Fusion**
(k = 60) and keeps the top 6 for the prompt. If embeddings are unavailable, search falls back to full-text.

Measured on 20 questions with known answers (`docs/retrieval-eval.md`): hybrid hit@6 20/20 and MRR 0.942,
against full-text 17/20 and vector-only 19/20.

## Consequences

- No extra service to deploy, back up or keep consistent; tenant isolation and deletes cascade like any table.
- RRF needs no score calibration between BM25-style and cosine scores.
- The vector scan is linear in the tenant's chunk count. Fine for hundreds or a few thousand chunks per tenant;
  beyond that, move vectors to a proper index (pgvector HNSW, Qdrant) behind the same `RetrievalService`.

## Alternatives considered

- **Vector database (Qdrant, Pinecone):** better at scale, but another moving part, another copy of tenant data,
  and vector-only search lost exact-term questions in the eval.
- **Full-text only:** simplest, but missed paraphrased questions (17/20).
