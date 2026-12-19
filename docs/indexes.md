# Review queue indexes, measured with EXPLAIN

The review queue (`GET /api/review`) lists unapproved questions across all questionnaires of a tenant,
optionally only those assigned to one member. These are the two hottest read queries after import, so each got
an index, and each index was checked with `EXPLAIN` against a real local database.

Reproduce with `scripts/explain-queue.ps1`: it runs every query twice, once with `IGNORE INDEX` for the new index
and once without, on the tenant with the most questions.

**Data:** MySQL 8.4, 504 questions in total, 126 for the measured tenant, 9 of them assigned to one member.

## 1. Queue by status

```sql
SELECT id FROM questions
WHERE tenant_id = ? AND status IN ('DRAFT', 'NEEDS_REVIEW')
ORDER BY questionnaire_id DESC, row_index LIMIT 50;
```

Index (V7): `idx_questions_queue_status (tenant_id, status, questionnaire_id, row_index)`

| | Index used | Type | Rows examined | Extra |
|---|---|---|---|---|
| Without | `idx_questions_tenant_questionnaire` | ref | 126 | Using index condition; Using filesort |
| **With** | `idx_questions_queue_status` | range | **11** | Using where; **Using index**; Using filesort |

MySQL jumps straight to the tenant's DRAFT and NEEDS_REVIEW rows instead of reading every question of the tenant
(126 → 11 rows, and it grows with the number of questionnaires). `Using index` means the query is answered from the
index alone, without reading table rows. `Using filesort` remains on purpose: with `status IN (two values)` MySQL
reads two ranges and has to merge them, but it now sorts 11 rows instead of 126.

## 2. "My questions"

```sql
SELECT id FROM questions
WHERE tenant_id = ? AND assignee_id = ? AND status IN ('EMPTY', 'DRAFT', 'NEEDS_REVIEW')
ORDER BY questionnaire_id DESC, row_index LIMIT 50;
```

### First attempt (V7): an index MySQL never used

V7 added `(tenant_id, assignee_id, status)`. EXPLAIN showed MySQL ignoring it and choosing
`fk_questions_assignee`, the single-column index that MySQL creates automatically for the `assignee_id` foreign key.
That choice is right: a user belongs to only a few tenants, so `assignee_id` alone is already very selective and the
`tenant_id` prefix adds nothing. The V7 index only cost write time.

### Fix (V8): one index instead of two

V8 drops both and adds `idx_questions_queue_assignee (assignee_id, status)`. With `assignee_id` first it also serves
the foreign key, so MySQL no longer needs a separate one: one index less, and the status filter is now in the index.

| | Index used | Type | Rows examined | Extra |
|---|---|---|---|---|
| Without | `idx_questions_tenant_questionnaire` | ref | 126 | Using index condition; Using where; Using filesort |
| **With** | `idx_questions_queue_assignee` | range | **11** | Using index condition; Using where; Using filesort |

Tenant isolation does not depend on the index: the query still filters `tenant_id` (Hibernate filter), MySQL simply
applies that condition after the index lookup.

## Takeaways

- Every index was justified by a plan, not by intuition. One of the two first attempts turned out to be useless.
- A foreign key already gives an index on its column. Making that index composite (`assignee_id, status`) was better
  than adding a second one.
- `Using filesort` is not automatically bad. Here it sorts a handful of already-filtered rows.
