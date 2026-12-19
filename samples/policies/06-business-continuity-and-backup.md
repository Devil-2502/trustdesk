# Business Continuity and Backup Policy

**Owner:** Chief Technology Officer · **Version:** 1.4 · **Effective:** 2 January 2026

## 1. Backups

- Production databases are backed up automatically every day, with continuous point-in-time recovery enabled.
- Uploaded customer files are stored with versioning and replicated daily.
- Backups are encrypted with AES-256 and stored in a separate AWS account and a separate region, Asia Pacific (Tokyo), ap-northeast-1, so that they survive the loss of the primary region or account.
- Backups are retained for 35 days.

## 2. Recovery objectives

- **Recovery Point Objective (RPO): 1 hour.** At most one hour of data may be lost.
- **Recovery Time Objective (RTO): 8 hours.** The service is restored within eight hours of a major disaster.

## 3. Testing

Backup restores are tested every quarter by restoring a full production backup into an isolated environment and checking data integrity. The full disaster recovery plan, including failover to the backup region, is exercised once a year. Results are documented and reviewed by the CTO.

## 4. Business continuity

The company can operate fully remotely. Critical roles have designated backups, and on-call rotations cover engineering and security 24/7.
