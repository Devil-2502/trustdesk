# Sample policies

Seven short security policies for **Acme Software JSC**, a fictional company. They are the knowledge base used to demo and evaluate TrustDesk against the sample questionnaire in `../questionnaires/`.

| File | Covers questionnaire sections |
|---|---|
| `01-information-security-policy.md` | 1. Governance (policy approval and review, security team, NDAs, training) |
| `02-access-control-policy.md` | 2. Access control (least privilege, MFA, reviews, leavers, passwords, shared accounts) |
| `03-cryptography-and-data-protection.md` | 3. Encryption, key management, tenant segregation, retention and deletion |
| `04-infrastructure-and-operations-security.md` | 4. Hosting, environments, hardening, patching · 5. Vulnerability management · 6. Logging |
| `05-incident-response-plan.md` | 7. Incident response and customer notification |
| `06-business-continuity-and-backup.md` | 8. Backups, RPO/RTO, restore tests |
| `07-vendor-and-compliance.md` | 9. Subprocessors, SOC 2, ISO 27001 |

Some details intentionally differ from what the questionnaire asks (for example, a 14-character minimum password when the question asks about 12, or weekly scans when it asks about monthly), so a good answer must quote the policy rather than just say "Yes".

Two questions are **deliberately not covered** by any policy, to check that the AI says it does not have enough information instead of inventing an answer:

- 4.3 Do you use a web application firewall (WAF)?
- 7.4 Have you experienced a security breach in the last 24 months?

All content is fictional and written for this project.
