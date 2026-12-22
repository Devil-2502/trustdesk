# 0005. Public demo: one tenant per visitor, cloned from a seeded template

**Status:** Accepted (v1.0)

## Context

A portfolio project is judged in the first minute, so visitors must try the real product without signing up.
A shared demo account fails quickly: visitors see and break each other's data, and anyone can spend the free
Gemini quota.

## Decision

On startup, the API seeds a hidden **template tenant** once through the normal services: 7 policies (parsed and
embedded), certification claims, a 42-question questionnaire drafted by the AI and partly approved (which fills
the answer library), and a second, empty questionnaire from another "customer". Each click on the demo button
clones the template into a **new tenant** with `INSERT … SELECT`, embeddings included, re-mapping chunk ids in
citations and in the library's citation snapshots, so the copy never points at template rows. The visitor gets
a password-less user and a JWT. Demo tenants expire after 24 hours and a nightly job deletes them (data cascades,
files and orphaned users are removed). Bucket4j limits sessions per IP and AI calls per demo tenant and per day.

## Consequences

- Opening a demo costs 0 LLM calls and well under a second; the template costs about 45 calls once.
- Visitors are isolated by the same tenant filter as real customers, which the demo itself shows off.
- The guided path (draft the second questionnaire) demonstrates the answer library: most answers are reused,
  only the new questions call the LLM.
- Limits are in memory, per instance; several instances would move buckets to MySQL or Redis.

## Alternatives considered

- **One shared, nightly-reset demo account:** visitors collide and can deface the demo.
- **Seed each demo through the AI:** about 45 LLM calls per visitor, which would exhaust a free tier in a day.
