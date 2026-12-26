# TrustDesk

[![CI](https://github.com/Devil-2502/trustdesk/actions/workflows/ci.yml/badge.svg)](https://github.com/Devil-2502/trustdesk/actions/workflows/ci.yml)

**AI-assisted answering for security questionnaires, with citations you can verify and a human in the loop.**

B2B vendors keep receiving 150–300-question security questionnaires (SIG, CAIQ, custom Excel sheets) from
enterprise customers. Filling one in means digging through policies and past answers for 5–15 hours.
TrustDesk imports the customer's own Excel file, drafts every answer from the company's policies with an exact
quote as evidence, routes uncertain answers to reviewers, reuses approved answers on the next questionnaire,
and exports the file back with its formatting intact.

**[Try the live demo →](https://trustdesk.letrungbao.tech)** (no sign-up; your own sample company, deleted after 24 hours)

![TrustDesk demo: drafting a 47-question supplier assessment, 37 answers reused from the approved library](docs/media/demo.gif)

## Results at a glance

Every number below comes from a script in this repository that anyone can re-run.

| What is measured | Result | How |
|---|---|---|
| Right answer type on 50 CAIQ-style questions | **50/50** | [`eval/answer_eval.py`](eval/answer_eval.py) · [report](docs/answer-eval.md), also runs in CI |
| Right policy cited (questions the policies cover) | **44/44** | same eval |
| Says "not enough information" when the policies are silent | **6/6**, 0 invented answers | same eval |
| Yes/No answers without a verified quote | **0** | same eval |
| Right passage in the 6 given to the LLM (hybrid retrieval) | **20/20**, MRR 0.942 | [`eval/retrieval_eval.py`](eval/retrieval_eval.py) · [report](docs/retrieval-eval.md) |
| LLM calls saved on a second customer's questionnaire | **85%** (7 calls for 47 questions) | [`eval/library_savings.py`](eval/library_savings.py) · [report](docs/library-savings.md) |
| API killed mid-job (`docker compose kill api`) | job resumed, **50/50 done, 0 duplicates** | [`scripts/kill_test.py`](scripts/kill_test.py) · [report](docs/kill-test.md) |
| Automated tests | 131 API tests on real MySQL (Testcontainers), 37 doc-service tests | CI on every pull request |

## How it works

1. **Upload policies** (`.pdf`, `.docx`, `.md`, `.txt`). They are split along headings into ~500-token chunks and
   embedded with Gemini.
2. **Upload the customer's questionnaire** (`.xlsx`) and click the question column, the answer column and the first
   row. Merged group headers and blank rows are skipped.
3. **Draft everything in the background.** For each question, the answer library is checked first; otherwise the
   6 most relevant chunks (full-text + vectors) go to the LLM, which must return an answer type and verbatim
   quotes. Progress streams to the browser live.
4. **The system checks the AI.** Each quote must appear word for word in a chunk the model was actually given.
   Confidence is computed, not self-reported; certification answers are blocked when the SOC 2 / ISO evidence on
   file has expired. Anything uncertain lands in the review queue.
5. **Review and approve.** Click a citation to see the source passage highlighted. Approved answers are locked and
   enter the library, so the next questionnaire asking the same thing costs no LLM call.
6. **Export** the customer's original file: only the answer cells change; dropdowns, styles, merged cells and other
   sheets survive.

## Features

**AI answers you can check**
- Structured JSON output (temperature 0), citations verified against the source text, fabricated quotes removed.
- Confidence computed by the system: HIGH only for a Yes/No backed by a verified quote.
- Certification claims (SOC 2, ISO 27001, PCI DSS) with expiry dates gate "Yes" answers.
- Answer library: approved answers reused by a hash of the normalized question (numbering, control IDs such as
  `IAM-02.`, case and punctuation ignored).

**Built for a team**
- Multi-tenant: one user can belong to several companies with a different role in each
  (`OWNER`, `REVIEWER`, `ANSWERER`, `VIEWER`); roles are read from the database on every request.
- Review queue across questionnaires, filtered by status and assignee; assignment to reviewers.
- Optimistic locking: two people saving the same answer get a conflict instead of a silent overwrite.
- LLM usage per questionnaire: calls, tokens, library hits.

**Reliable under load and failure**
- Background jobs claimed with `SELECT … FOR UPDATE SKIP LOCKED`; leases make saving exactly-once.
- Rate limits (429, "model overloaded") retried with exponential backoff and jitter; LLM calls paced to the quota.
- Live progress over Server-Sent Events; closing the tab does not stop the job.

**Ready to show**
- Public demo mode: each visitor gets a private copy of a seeded sample company, cloned in SQL with no LLM calls,
  deleted after 24 hours; Bucket4j limits sessions per IP and the daily AI budget.
- One-command local stack; production compose with Caddy (automatic HTTPS), backups and a deploy guide.

## Architecture

```mermaid
flowchart LR
    U((Browser)) -- HTTPS --> C[Caddy<br/>TLS, security headers]
    C --> W[web<br/>React + TypeScript<br/>nginx]
    W -- /api, SSE --> A
    subgraph A[api · Spring Boot 3 · Java 21]
        direction TB
        R[REST + Security<br/>JWT, roles, tenant filter]
        J[Draft job workers<br/>SKIP LOCKED, leases, backoff]
        V[Retrieval + citation verifier<br/>claims policy, answer library]
        S[Demo mode<br/>template cloning, Bucket4j]
    end
    A --> M[(MySQL 8.4<br/>FULLTEXT + vectors<br/>Flyway migrations)]
    A -- parse · embed · draft --> D[doc-service<br/>FastAPI, stateless]
    D --> G[Gemini API]
```

| Component | Stack | Responsibility |
|---|---|---|
| `apps/web` | React 19, TypeScript, Vite, nginx | UI; nginx serves the app and proxies `/api` |
| `apps/api` | Java 21, Spring Boot 3, Spring Security, JPA, Flyway, Bucket4j | Auth, tenancy, questionnaires, retrieval, citation verification, claims, library, jobs, demo; owns the database |
| `apps/doc-service` | Python 3.12, FastAPI | Stateless document parsing and chunking, Gemini embeddings and drafting; never trusted, never sees the database |
| MySQL | 8.4 | Single schema shared by all tenants, isolated by `tenant_id` |
| Caddy | 2 | Production only: HTTPS with automatic certificates, the only public entry point |

### Architecture decisions

The decisions that shape the system, with their trade-offs and the alternatives that were rejected:

| ADR | Decision |
|---|---|
| [0001](docs/adr/0001-tenant-isolation-with-hibernate-filters.md) | Shared schema; tenant isolation enforced by a Hibernate filter enabled in the transaction manager |
| [0002](docs/adr/0002-hybrid-retrieval-in-mysql.md) | Hybrid retrieval in MySQL (FULLTEXT + vectors, Reciprocal Rank Fusion) instead of a vector database |
| [0003](docs/adr/0003-verify-citations-and-compute-confidence.md) | The system, not the model, verifies citations and decides confidence |
| [0004](docs/adr/0004-job-queue-in-mysql-with-skip-locked.md) | Background jobs in MySQL with `SKIP LOCKED` and leases instead of a message broker |
| [0005](docs/adr/0005-demo-tenants-cloned-from-a-template.md) | Public demo: one tenant per visitor, cloned from a seeded template |

<details>
<summary><b>More engineering decisions</b></summary>

| Decision | Why |
|---|---|
| `findVisibleById` (JPQL) instead of `findById` | Hibernate filters do **not** apply to `EntityManager.find()`; a JPQL query does, plus a second tenant check. |
| 404 (not 403) for another tenant's resource | Does not reveal that the id exists. |
| Native SQL always filters `tenant_id` explicitly | Hibernate filters do not apply to native queries; tests prove another tenant gets nothing. |
| Library matching is exact on the normalized question | A wrong fuzzy match would reuse the answer to a different question. |
| One running job per questionnaire via `UNIQUE (questionnaire_id, active)` | Two clicks or two users get the same job, without a check-then-insert race. |
| SSE read with `fetch`, not `EventSource` | `EventSource` cannot send an `Authorization` header; a JWT in the URL would leak into proxy logs. |
| AI eval behind a PR label | Real LLM calls cost quota and minutes; the 50-question eval runs when a change can affect answers and blocks below 80%. |
| Export edits the customer's own workbook | Only answer cells change, so formatting survives; rebuilding a new file would lose it. |
| doc-service not reachable from the internet in production | It spends the Gemini quota; Caddy exposes only `/ai/health`. |
| Same error for unknown email and wrong password, plus a dummy BCrypt check | Prevents account enumeration by message or by response time. |
| Password length capped at 72 | BCrypt silently ignores bytes beyond 72. |
| `VARCHAR` + `CHECK` instead of MySQL `ENUM` | Adding a value does not need a table-locking `ALTER TABLE`. |
| Indexes checked with `EXPLAIN` | Review-queue queries went from scanning 126 rows to an 11-row range ([notes](docs/indexes.md)). |
| Errors as RFC 9457 Problem Details | One consistent error shape for clients. |

</details>

## Run locally

Requires Docker Desktop. A free Gemini API key ([Google AI Studio](https://aistudio.google.com/apikey)) enables
embeddings and drafting; without it, upload, Excel round-trip and full-text search still work.

```bash
cp .env.example .env          # set passwords, JWT_SECRET and GEMINI_API_KEY
docker compose up --build
```

| URL | What |
|---|---|
| http://localhost:3000 | Web app (service status at `/#/status`) |
| http://localhost:8080/api/health | API |
| http://localhost:8000/health | Doc service |

To try the demo mode locally, set `DEMO_ENABLED=true` in `.env`: the first start seeds the sample company
(about 45 LLM calls, 3–4 minutes), then the login page shows the demo button.
Sample policies and questionnaires live in [`samples/`](samples/).

## Deploy

One small VM (2 vCPU, 4 GB) runs the whole stack behind Caddy with automatic HTTPS:

```bash
cp deploy/env.prod.example .env    # set DOMAIN, secrets and GEMINI_API_KEY
docker compose -f docker-compose.prod.yml up -d --build
```

Step-by-step guide for Oracle Cloud Always Free or Azure for Students, plus backups and updates:
[`docs/deploy.md`](docs/deploy.md).

## Tests and evaluation

```bash
cd apps/api && mvn verify                                   # unit + Testcontainers integration tests
cd apps/doc-service && pip install -r requirements-dev.txt && pytest
cd apps/web && npm ci && npm run lint && npm run build

python eval/answer_eval.py --out docs/answer-eval.md        # 50 CAIQ-style questions (needs the stack running)
python eval/retrieval_eval.py --out docs/retrieval-eval.md  # full-text vs vector vs hybrid
python eval/library_savings.py --out docs/library-savings.md
python scripts/kill_test.py --out docs/kill-test.md         # kill the API mid-job, check MySQL afterwards
```

CI runs the three test suites on every pull request; adding the `eval` label also runs the 50-question AI eval
against the full Docker stack and fails the PR below 80%. A PowerShell smoke test (26 checks) is in
[`scripts/smoke-test.ps1`](scripts/smoke-test.ps1).

<details>
<summary><b>API reference</b></summary>

| Method | Path | Auth | Description |
|---|---|---|---|
| `GET` | `/api/health` | – | Liveness |
| `POST` | `/api/auth/register` | – | Create user + tenant, returns a token (user becomes `OWNER`) |
| `POST` | `/api/auth/login` | – | Returns a token; optional `tenantId` to pick a tenant |
| `GET` | `/api/me` | Bearer | Current user, tenant, role, and whether this is a demo session |
| `GET` | `/api/demo` | – | Whether the demo is enabled and ready |
| `POST` | `/api/demo/session` | – | Open a demo: a private copy of the sample company, returns a token |
| `POST` | `/api/questionnaires/upload` | Bearer | Upload a customer `.xlsx` (multipart, part `file`) |
| `GET` | `/api/questionnaires` | Bearer | List the tenant's questionnaires |
| `GET` | `/api/questionnaires/{id}/preview` | Bearer | Sheets and first rows, to pick columns |
| `PUT` | `/api/questionnaires/{id}/mapping` | Bearer | Choose sheet, question/answer columns and start row; extracts questions |
| `GET` | `/api/questionnaires/{id}/questions` | Bearer | Questions with their cell location (e.g. `Questionnaire!C12`) and citations |
| `PUT` | `/api/questionnaires/{id}/questions/{qid}/answer` | Bearer | Edit an answer (with `version` for optimistic locking) |
| `POST` | `/api/questionnaires/{id}/questions/{qid}/draft` | Bearer | Draft one answer with verified citations (409 if approved) |
| `PUT` | `/api/questionnaires/{id}/questions/{qid}/status` | Bearer | Approve, reopen or flag an answer |
| `POST` | `/api/questionnaires/{id}/draft-jobs` | Bearer | Draft every unanswered question in the background (202); already running → same job (200) |
| `GET` | `/api/questionnaires/{id}/draft-jobs/latest` | Bearer | Latest job of a questionnaire (204 if none) |
| `GET` | `/api/draft-jobs/{jobId}` | Bearer | Job progress: done, skipped, failed, LLM calls vs library hits |
| `GET` | `/api/draft-jobs/{jobId}/events` | Bearer | Server-Sent Events: one `progress` event per finished question |
| `DELETE` | `/api/draft-jobs/{jobId}` | Bearer | Stop a job |
| `GET` | `/api/questionnaires/{id}/usage` | Bearer | LLM calls, tokens and library hits |
| `GET` | `/api/questionnaires/{id}/export` | Bearer | Download the **original** file with answers filled in |
| `POST` | `/api/documents` | Bearer | Add a policy: parsed, chunked and embedded |
| `GET` | `/api/documents` | Bearer | List documents |
| `GET` | `/api/documents/{id}/chunks` | Bearer | See how a document was chunked |
| `GET` | `/api/documents/chunks/{chunkId}` | Bearer | One source passage (what a citation points to) |
| `DELETE` | `/api/documents/{id}` | Bearer | Remove a document and its chunks |
| `GET` | `/api/library` | Bearer | Approved answers available for reuse |
| `GET` | `/api/review?status=NEEDS_REVIEW&assignee=me` | Bearer | Review queue across questionnaires |
| `PUT` | `/api/questions/{qid}/assignee` | Bearer | Assign a question (owner or reviewer) |
| `GET/POST/PUT/DELETE` | `/api/team/members` | Bearer | Team members and roles (owner only for changes) |
| `GET` | `/api/claims` | Bearer | Certification claims (SOC 2, ISO 27001, PCI DSS) with expiry dates |
| `PUT/DELETE` | `/api/claims/{SOC2\|ISO27001\|PCI_DSS}` | Bearer | Record or remove a claim: `held`, `validUntil`, `evidence` |
| `GET` | `/api/search?q=...&k=6&mode=hybrid` | Bearer | Debug retrieval: the chunks the AI would get, with both ranks |

</details>

## Roadmap

| Version | Scope | Status |
|---|---|---|
| v0.1 | Monorepo, Docker Compose, CI, JWT auth, multi-tenancy, isolation tests | ✅ |
| v0.2 | Excel import/export preserving the customer's formatting; web UI | ✅ |
| v0.3 | Policies parsed, chunked, embedded; hybrid retrieval with eval | ✅ |
| v0.4 | LLM drafting with structured output, citation verifier, certification claims, review UI | ✅ |
| v0.5 | Review queue, roles, optimistic locking, answer library (85% fewer LLM calls) | ✅ |
| v0.6 | Background jobs (SKIP LOCKED, leases, backoff), SSE progress, AI eval in CI, crash test | ✅ |
| v1.0 | Public demo mode, Bucket4j limits, production deployment with HTTPS, ADRs | ✅ |

Ideas after v1.0: near-duplicate question suggestions from the library, SSO for teams, Redis-backed limits and
progress for several API instances.

## Project structure

```
apps/
  api/            Spring Boot backend (tenancy, retrieval, verifier, jobs, demo)
  doc-service/    FastAPI: parsing, chunking, Gemini embeddings and drafting
  web/            React frontend
deploy/           Caddyfile and production environment template
docs/             ADRs, deploy guide, eval and test reports
eval/             answer-quality, retrieval and library-savings evaluations
samples/          sample policies and questionnaires (fictional company "Acme Software")
scripts/          smoke test, kill test, backups
```

## License

[MIT](LICENSE) © 2026 Lê Trung Bảo. The sample policies describe a fictional company.
