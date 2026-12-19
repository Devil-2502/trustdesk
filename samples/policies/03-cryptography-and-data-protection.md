# Cryptography and Data Protection Policy

**Owner:** Head of Information Security · **Version:** 2.0 · **Effective:** 2 January 2026

## 1. Data classification

Customer data is classified as Confidential, the highest classification. It may only be stored in approved production systems and must never be copied to laptops, personal devices or non-production environments.

## 2. Encryption at rest

All customer data is encrypted at rest using AES-256. This covers the production databases, object storage, backups and log archives. Encryption is provided by the cloud provider's managed storage encryption, with keys held in AWS Key Management Service (KMS). Employee laptops use full-disk encryption (BitLocker or FileVault), enforced through device management.

## 3. Encryption in transit

All connections carrying customer data use TLS 1.2 or higher; TLS 1.3 is preferred. TLS 1.0, TLS 1.1 and weak cipher suites are disabled on every public endpoint. Internal traffic between services is also encrypted with TLS. HTTP Strict Transport Security (HSTS) is enabled.

## 4. Key management

Encryption keys are managed in AWS KMS and never leave it in plaintext. Customer master keys are rotated automatically every 12 months. Access to key management is limited to two members of the security team, and every use of a key is logged in AWS CloudTrail. Application secrets such as API keys and database passwords are stored in AWS Secrets Manager and rotated at least every 90 days, or immediately if a compromise is suspected.

## 5. Tenant segregation

The platform is multi-tenant. Each customer's data is logically segregated: every record carries a tenant identifier, and a mandatory data-access filter in the application restricts every query to the caller's tenant. Automated tests verify on every code change that one tenant cannot read another tenant's data. Uploaded files are stored under a per-tenant prefix.

## 6. Data retention and deletion

Acme Software maintains a documented data retention schedule:

| Data | Retention |
|---|---|
| Customer content (questionnaires, documents, answers) | For the duration of the contract |
| Backups | 35 days, then automatically deleted |
| Security and audit logs | 12 months |
| Billing records | 10 years, as required by law |

When a contract ends, the customer can export their data for 30 days. All customer content is then permanently deleted from production systems within 30 days, and removed from backups as those backups expire (at most 35 days later). Customers can also request earlier deletion. Deletion is confirmed to the customer in writing on request.
