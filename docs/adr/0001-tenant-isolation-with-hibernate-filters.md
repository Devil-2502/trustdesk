# 0001. Shared schema, tenant isolation enforced by a Hibernate filter

**Status:** Accepted (v0.1)

## Context

TrustDesk is multi-tenant: every company's policies, questionnaires and answers must be invisible to every
other company. Security questionnaire content is exactly the kind of data a customer would leave over if it
leaked. The options were a database per tenant, a schema per tenant, or one shared schema with a `tenant_id`
column on every table.

## Decision

One shared schema. Every tenant-owned table has `tenant_id`, and every entity extends `TenantScopedEntity`,
which carries a Hibernate `@Filter`. A custom `JpaTransactionManager` enables the filter with the caller's tenant
(from the JWT) at the start of **every** transaction, including the ones Spring Data opens for repository calls.
`tenant_id` is set on insert and has no setter.

Known gaps are closed explicitly: Hibernate filters do not apply to `EntityManager.find()` (so services use
JPQL `findVisibleById` plus a tenant check) or to native SQL (so retrieval and job SQL carry `tenant_id = ?`
themselves). Another tenant's resource returns 404, not 403, so ids cannot be probed.

## Consequences

- A developer cannot forget the `WHERE tenant_id = ?` in ordinary JPA code; integration tests prove that tenant B
  gets nothing from tenant A for every resource.
- One database to run, migrate and back up; Flyway migrations apply once.
- Native SQL is the escape hatch and the risk: every native query is reviewed for its tenant condition, and the
  two deliberate cross-tenant queries (the job worker claiming work, the nightly demo cleanup) are documented.
- Noisy neighbours share one MySQL; acceptable at this scale, and per-tenant rate limits exist for the demo.

## Alternatives considered

- **Database or schema per tenant:** strongest isolation, but migrations, connection pools and backups multiply
  with tenants, which is too much operations for one developer and a free-tier server.
- **Row-level checks in each service method:** easy to forget in one place; the filter makes the safe path the
  default one.
