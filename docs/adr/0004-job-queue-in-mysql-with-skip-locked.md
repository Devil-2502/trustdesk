# 0004. Background jobs in MySQL with SKIP LOCKED and leases

**Status:** Accepted (v0.6)

## Context

Drafting a 50-question questionnaire takes minutes, mostly waiting on a rate-limited LLM. It must run in the
background, survive a browser closing and an API restart, never draft the same question twice at once, never
save an answer twice, and retry rate-limit errors without hammering the provider.

## Decision

A `draft_jobs` table and one `draft_job_items` row per question. Workers claim the next item with
`SELECT … FOR UPDATE SKIP LOCKED`, mark it `RUNNING` with a random lease token and an expiry (2 minutes), call the
LLM **outside** any transaction, then save the answer and mark the item `DONE` in **one** transaction that first
checks the lease token still matches. Expired leases go back to the queue. Transient errors (429, overloaded,
unreachable) are retried with exponential backoff and jitter, up to 5 attempts; permanent errors fail at once.
`UNIQUE (job_id, question_id)` and `UNIQUE (questionnaire_id, active)` make job creation idempotent. Progress is
pushed to the browser over Server-Sent Events.

## Consequences

- At-least-once drafting, exactly-once saving: killing the API mid-job (`docker compose kill api`) at 12/50
  finished 50/50 with 0 duplicate and 0 missing answers (`docs/kill-test.md`).
- No broker to deploy, and no dual write: an answer and the job state that says it is done commit together.
- Lock order is fixed (job row, then item rows) and the claim transaction never waits on the job row, which
  rules out the deadlock found while designing the completion check.
- A dead worker delays its in-flight question by up to one lease. SSE subscribers live in memory, so several API
  instances would need Redis pub/sub for progress (the queue itself already works across instances).

## Alternatives considered

- **RabbitMQ / Kafka:** solid, but an extra service and a dual-write problem between the broker and MySQL.
- **Spring `@Async` / in-memory executor:** loses work on restart and cannot coordinate several instances.
