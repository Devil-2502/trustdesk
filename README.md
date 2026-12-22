# TrustDesk

[![CI](https://github.com/Devil-2502/trustdesk/actions/workflows/ci.yml/badge.svg)](https://github.com/Devil-2502/trustdesk/actions/workflows/ci.yml)

**AI-assisted answering for security questionnaires, with verifiable citations and a human in the loop.**

B2B vendors regularly receive 150–300 question security questionnaires (SIG, CAIQ, custom Excel sheets) from enterprise customers. Filling one in means digging through policies and past answers, and typically takes 5–15 hours. TrustDesk imports the customer's Excel file, drafts each answer from the company's own policies with citations, lets reviewers approve them, and exports the file back in its original format.

> **Status: v0.6 (background jobs, measured AI quality).** Upload policies and a customer questionnaire; a background job drafts every answer from your own policies while you watch progress live, every citation is checked against the source text, and your team reviews and approves before exporting the original Excel file. On 50 CAIQ-style questions the AI picks the right answer **50/50** times and says "not enough information" instead of inventing on all 6 questions the policies do not cover; the job survives the API being killed mid-run with no duplicate writes. Approved answers are reused on the next questionnaire (85% fewer LLM calls). Deployment and a public demo come next — see the [roadmap](#roadmap).

---

## What works today (v0.6)

- **Draft a whole questionnaire in the background**: one click starts a job on the server; progress streams to the browser over Server-Sent Events, and closing the tab does not stop it. Workers claim questions with `SELECT … FOR UPDATE SKIP LOCKED`, so several workers (or API containers) never draft the same question.
- **Survives crashes, never writes twice**: each claimed question carries a lease; saving the answer and marking the question done happen in one transaction, only if the lease is still held. Killing the API container mid-job (`docker compose kill api`): the job resumed on its own, 50/50 questions done, 0 duplicates. [Report](docs/kill-test.md).
- **Rate limits handled**: 429 and "model overloaded" errors are retried with exponential backoff and jitter; a missing API key fails at once instead of retrying. LLM calls are paced to fit the free tier.
- **AI quality measured on every relevant PR**: 50 CAIQ-style questions with expected answers. Latest run: right answer type 50/50, right policy cited 44/44, "not enough information" on 6/6 uncovered questions, 0 Yes/No answers without a verified citation. Runs in GitHub Actions when a PR has the `eval` label and fails below 80%. [Report](docs/answer-eval.md).

- **Answer library that pays for itself**: approved answers are stored by a hash of the normalized question (numbering, control IDs like `IAM-02.`, case and punctuation ignored) and reused without calling the LLM. On a second customer's questionnaire with a different layout and wording, 40 of 47 questions came from the library: **85% fewer LLM calls, 6× fewer tokens**. Library answers still go through the certification-expiry check. [Full report](docs/library-savings.md).
- **Team review**: a review queue across all questionnaires, filtered by status and assignee ("mine", "unassigned"), with pagination. Owners and reviewers assign questions; roles decide who can edit, approve or only read.
- **No lost edits**: optimistic locking on every question; if two people save the same answer, the second gets a clear conflict instead of overwriting.
- **Usage you can see**: every LLM call is logged with its token counts; each questionnaire shows LLM calls, tokens and library hits.
- **Indexes checked with `EXPLAIN`**: the queue queries went from scanning 126 rows to an 11-row index range. [Notes](docs/indexes.md).

- **AI-drafted answers with verified citations**: for each question, the 6 most relevant policy chunks go to Gemini (structured JSON output, temperature 0). The API then checks every citation: it must point to one of those 6 chunks and the quote must appear **verbatim** in it. Fabricated or paraphrased citations are removed and the answer is sent for review.
- **Confidence computed by the system, not the model**: HIGH only for a Yes/No backed by verified citations; partial answers, rejected citations or "not enough information" become `NEEDS_REVIEW`.
- **Says "not enough information" instead of inventing**: questions the policies do not cover are answered as such (checked on two deliberately uncovered questions).
- **Certification claims with expiry dates**: a "Yes" to a SOC 2 / ISO 27001 / PCI DSS question stays high-confidence only if a non-expired claim is on file. On the sample data, the policy cites a SOC 2 report for Jan–Jun 2025, so the AI's "Yes" is flagged: *SOC 2 evidence expired on 2026-06-30*.
- **Review workflow**: draft, review, approve; approved answers are locked and cannot be overwritten by the AI. Clicking a citation opens the source passage with the quote highlighted.

- **Knowledge base**: upload policies (`.pdf`, `.docx`, `.md`, `.txt`); they are split into ~500-token chunks along headings and embedded with Gemini (`gemini-embedding-001`, 768 dims).
- **Hybrid retrieval**: MySQL FULLTEXT + vector similarity, fused with Reciprocal Rank Fusion. Falls back to full-text if embeddings are unavailable.
- **Measured, not guessed**: `eval/retrieval_eval.py` compares full-text, vector and hybrid on 20 questions with known answers. Hybrid: hit@6 20/20, hit@1 18/20, MRR 0.942. [Full report](docs/retrieval-eval.md).

- **Excel import**: upload the customer's `.xlsx`, preview any sheet, click the question column, the answer column and the first row. Group headers (merged cells) and blank rows are skipped; formulas are evaluated.
- **Answer editor**: every question keeps its exact cell (`Questionnaire!C12`); answers autosave, with progress and an "unanswered" filter.
- **Export that keeps the customer's file intact**: only the answer cells change; merged cells, dropdowns, styles and other sheets survive. Covered by round-trip tests.
- **Web app**: sign up / log in, drag-and-drop upload, column picker that guesses the mapping for you.

- **Multi-tenant accounts**: one user can belong to several companies, with a different role in each (`OWNER`, `ANSWERER`, `REVIEWER`, `VIEWER`).
- **JWT authentication**: register, log in, `GET /api/me`; stateless, 1-hour tokens.
- **Automatic tenant isolation**: every database query is filtered by the caller's tenant without developers writing `WHERE tenant_id = ?`. Proven by integration tests against a real MySQL.
- **One-command local stack** with Docker Compose, and CI on every pull request.

## Architecture

```mermaid
flowchart LR
    U[Browser] --> W[web<br/>React + TypeScript<br/>nginx]
    W -- /api --> A[api<br/>Spring Boot 3<br/>Security · JPA · Flyway]
    A -- parse · embed · draft --> D[doc-service<br/>FastAPI<br/>parse · chunk · embed · draft]
    A --> M[(MySQL 8.4<br/>FULLTEXT + vectors)]
    D --> G[Gemini API<br/>embeddings · generateContent]
```

| Component | Stack | Responsibility |
|---|---|---|
| `apps/web` | React, TypeScript, Vite, nginx | UI; nginx proxies `/api` and `/ai` |
| `apps/api` | Java 21, Spring Boot 3, Spring Security, JPA, Flyway | Auth, tenancy, questionnaires, hybrid retrieval, citation verification, claims; owns the database |
| `apps/doc-service` | Python, FastAPI | Stateless: document parsing and chunking, Gemini embeddings and answer drafting (no database, never trusted) |
| MySQL | 8.4 | Schema managed by Flyway migrations |

## Engineering decisions

| Decision | Why |
|---|---|
| Tenant filter enabled in a custom `JpaTransactionManager` | Every new transaction (including the ones Spring Data opens for repositories) gets the Hibernate tenant filter. Nobody can forget to filter. |
| `findVisibleById` (JPQL) instead of `findById` | Hibernate filters do **not** apply to `EntityManager.find()`. A JPQL query does, plus a second tenant check in the service. |
| 404 (not 403) for another tenant's resource | Does not reveal that the id exists. |
| Hybrid retrieval fused with Reciprocal Rank Fusion | Full-text catches exact terms (`SOC 2`, `TLS 1.2`), vectors catch paraphrases (`2FA` vs `multi-factor`). RRF merges the two rankings without tuning score scales. |
| Certification answers are gated by a claims table | Policies go stale. A "Yes" to "Do you have a SOC 2 report?" stays high-confidence only if a non-expired claim is on file; otherwise it is flagged for review. |
| Approved answers are reused by exact normalized-question hash | Questionnaires repeat the same questions. A SHA-256 of the normalized question (numbering, control IDs, case, spacing and punctuation removed) finds an approved answer with one indexed lookup and skips the LLM. Matching is deliberately exact: a wrong match would reuse the answer to a different question. |
| Roles read from the database, not the JWT | A role change takes effect on the next request instead of when the old token expires. Answerers edit, reviewers approve and assign, viewers only read. |
| Job queue in MySQL with `FOR UPDATE SKIP LOCKED` | No extra broker to run. Workers skip rows another worker holds instead of waiting, so throughput scales with workers and no question is drafted twice. |
| Lease + "save and mark done" in one transaction | A worker that dies mid-question loses its lease and the question is redrafted; a worker that comes back late cannot save, because its lease token no longer matches. At-least-once drafting, exactly-once saving. |
| One running job per questionnaire enforced by a unique key | `UNIQUE (questionnaire_id, active)` with `active = NULL` once finished: two clicks (or two users) get the same job, without a check-then-insert race. |
| SSE read with `fetch`, not `EventSource` | `EventSource` cannot send an `Authorization` header; putting the JWT in the URL would leak it into proxy logs. |
| AI eval behind a PR label | Real LLM calls cost quota and minutes, so the 50-question eval runs only when a change can affect answers (prompt, chunking, retrieval) and blocks the PR below 80%. |
| Optimistic locking on questions | Two reviewers editing the same answer: the second save gets 409 instead of silently overwriting the first. |
| Native SQL always filters `tenant_id` explicitly | Hibernate filters do not apply to native queries, so the retrieval SQL carries the tenant condition itself, and a test proves another tenant gets nothing. |
| Export edits the customer's own workbook | Only answer cells change, so merged cells, dropdowns, styles and other sheets survive. Rebuilding a new file would lose them. |
| Same error for unknown email and wrong password, plus a dummy BCrypt check | Prevents account enumeration by message or by response time. |
| Password length capped at 72 | BCrypt silently ignores bytes beyond 72. |
| `VARCHAR` + `CHECK` for roles, not MySQL `ENUM` | Adding a role does not require a table-locking `ALTER TABLE`. |
| Errors as RFC 9457 Problem Details | One consistent error shape for clients. |

More detail in [`docs/`](docs/).

## API

| Method | Path | Auth | Description |
|---|---|---|---|
| `GET` | `/api/health` | – | Liveness |
| `POST` | `/api/auth/register` | – | Create user + tenant, returns a token (user becomes `OWNER`) |
| `POST` | `/api/auth/login` | – | Returns a token; optional `tenantId` to pick a tenant |
| `GET` | `/api/me` | Bearer | Current user, tenant and role |
| `POST` | `/api/questionnaires` | Bearer | Create a questionnaire in the caller's tenant |
| `GET` | `/api/questionnaires` | Bearer | List the caller's tenant's questionnaires |
| `GET` | `/api/questionnaires/{id}` | Bearer | Get one (404 if it belongs to another tenant) |
| `POST` | `/api/questionnaires/upload` | Bearer | Upload a customer `.xlsx` (multipart, part `file`) |
| `GET` | `/api/questionnaires/{id}/preview` | Bearer | Sheets and first rows, to pick columns |
| `PUT` | `/api/questionnaires/{id}/mapping` | Bearer | Choose sheet, question/answer columns and start row; extracts questions |
| `GET` | `/api/questionnaires/{id}/questions` | Bearer | Questions with their cell location (e.g. `Questionnaire!C12`) |
| `PUT` | `/api/questionnaires/{id}/questions/{qid}/answer` | Bearer | Edit an answer (blank clears it) |
| `GET` | `/api/questionnaires/{id}/export` | Bearer | Download the **original** file with answers filled in, formatting kept |
| `POST` | `/api/documents` | Bearer | Add a policy (`.pdf`, `.docx`, `.md`, `.txt`) to the knowledge base: chunked and embedded |
| `GET` | `/api/documents` | Bearer | List the tenant's documents |
| `GET` | `/api/documents/{id}/chunks` | Bearer | See how a document was chunked |
| `DELETE` | `/api/documents/{id}` | Bearer | Remove a document and its chunks |
| `POST` | `/api/questionnaires/{id}/questions/{qid}/draft` | Bearer | AI-drafted answer with **verified** citations, confidence and review status; saved on the question (409 if already approved) |
| `PUT` | `/api/questionnaires/{id}/questions/{qid}/status` | Bearer | Approve (`APPROVED`), reopen (`DRAFT`) or flag (`NEEDS_REVIEW`) an answer |
| `POST` | `/api/questionnaires/{id}/draft-jobs` | Bearer | Draft every unanswered question in the background (202). Already running → the same job (200) |
| `GET` | `/api/questionnaires/{id}/draft-jobs/latest` | Bearer | Latest job of a questionnaire (204 if none) |
| `GET` | `/api/draft-jobs/{jobId}` | Bearer | Job progress: done, skipped, failed, LLM calls vs library hits |
| `GET` | `/api/draft-jobs/{jobId}/events` | Bearer | Server-Sent Events: one `progress` event per finished question |
| `DELETE` | `/api/draft-jobs/{jobId}` | Bearer | Stop a job; questions not started yet are cancelled |
| `GET` | `/api/questionnaires/{id}/usage` | Bearer | LLM calls, tokens and answers reused from the library for a questionnaire |
| `GET` | `/api/library` | Bearer | Approved answers reused for identical questions in later questionnaires |
| `GET` | `/api/review?status=NEEDS_REVIEW&assignee=me` | Bearer | Review queue across all questionnaires, filtered by status and assignee |
| `PUT` | `/api/questions/{qid}/assignee` | Bearer | Assign a question to a member (owner or reviewer) |
| `GET/POST/PUT/DELETE` | `/api/team/members` | Bearer | Team members and roles (owner only for changes) |
| `GET` | `/api/claims` | Bearer | Certification claims (SOC 2, ISO 27001, PCI DSS) with expiry dates |
| `PUT` | `/api/claims/{SOC2\|ISO27001\|PCI_DSS}` | Bearer | Record a claim: `held`, `validUntil`, `evidence` |
| `GET` | `/api/search?q=...&k=6&mode=hybrid` | Bearer | Debug retrieval: the chunks the AI would get, with full-text and vector ranks (`mode`: `hybrid`, `fulltext`, `vector`) |

## Run locally

Requires Docker Desktop.

```bash
cp .env.example .env          # then change the passwords and JWT_SECRET
docker compose up --build
```

| URL | What |
|---|---|
| http://localhost:3000 | Web app (status page at `/#/status`) |
| http://localhost:8080/api/health | API |
| http://localhost:8000/health | Doc service |

If port 3306 is taken by another MySQL, set `MYSQL_HOST_PORT` in `.env`.

## Tests

```bash
cd apps/api && mvn verify                                   # unit + Testcontainers integration tests
cd apps/doc-service && pip install -r requirements-dev.txt && pytest
cd apps/web && npm ci && npm run lint && npm run build
```

End-to-end smoke test against the running stack (Windows PowerShell), 26 checks covering auth, tenant isolation, Excel import/export, knowledge base and search:

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\smoke-test.ps1
```

Crash test: kill the API container in the middle of a draft job, then check in MySQL that the job finished with no duplicate or missing answers:

```bash
python scripts/kill_test.py --out docs/kill-test.md
```

## Roadmap

| Version | Scope | Status |
|---|---|---|
| v0.1 | Monorepo, Docker Compose, CI, JWT auth, multi-tenancy, isolation tests | ✅ |
| v0.2 | Import/export Excel questionnaires, preserving the original formatting; web UI | ✅ |
| v0.3 | Upload policies → parse, chunk, embed; hybrid retrieval (full-text + vector), retrieval eval | ✅ |
| v0.4 | LLM-drafted answers with structured output, citation verifier, certification claims, review UI | ✅ |
| v0.5 | Review queue, roles, optimistic locking, library of approved answers (85% fewer LLM calls on a repeat questionnaire) | ✅ |
| v0.6 | Background jobs (SKIP LOCKED, leases, retry with backoff), live progress over SSE, 50-question AI eval in CI, crash test | ✅ |
| v1.0 | Public demo mode, deployment | ⏳ |

## Project structure

```
apps/
  api/            Spring Boot backend
  doc-service/    FastAPI document service
  web/            React frontend
docs/             guides and architecture decisions
eval/             retrieval eval, answer-library savings, AI answer-quality eval
samples/          sample questionnaire and policies
scripts/          smoke tests, kill test
```
