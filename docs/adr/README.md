# Architecture decision records

Short records of the decisions that shape TrustDesk: the context, what was decided, and what it costs.
Format: [Michael Nygard's ADR template](https://cognitect.com/blog/2011/11/15/documenting-architecture-decisions).

| # | Decision | Status |
|---|---|---|
| [0001](0001-tenant-isolation-with-hibernate-filters.md) | Shared schema, tenant isolation enforced by a Hibernate filter in the transaction manager | Accepted |
| [0002](0002-hybrid-retrieval-in-mysql.md) | Hybrid retrieval (MySQL FULLTEXT + vectors fused with RRF) instead of a vector database | Accepted |
| [0003](0003-verify-citations-and-compute-confidence.md) | The system, not the model, verifies citations and decides confidence | Accepted |
| [0004](0004-job-queue-in-mysql-with-skip-locked.md) | Background jobs in MySQL with `SKIP LOCKED` and leases instead of a message broker | Accepted |
| [0005](0005-demo-tenants-cloned-from-a-template.md) | Public demo: one tenant per visitor, cloned from a seeded template | Accepted |
