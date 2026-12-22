# Infrastructure and Operations Security Policy

**Owner:** Chief Technology Officer · **Version:** 1.6 · **Effective:** 2 January 2026

## 1. Hosting

The production platform runs on Amazon Web Services (AWS) in the Asia Pacific (Singapore) region, ap-southeast-1, across three availability zones. Customer data is not stored or processed outside this region, except for the subprocessors listed in the Vendor and Subprocessor Management Policy. Acme Software does not operate its own data centers; physical security is provided by AWS.

## 2. Environment separation

Production, staging and development run in separate AWS accounts with separate networks and separate credentials. Developers have no standing access to production. Production customer data is never copied into staging or development; test environments use synthetic data only.

## 3. Network security

Production services run in private subnets with no direct internet access. Inbound traffic reaches the platform only through a load balancer. Security groups deny all traffic by default and allow only required ports. Administrative access goes through a bastion host protected by single sign-on and MFA.

## 4. System hardening

Servers and containers are built from hardened, minimal base images aligned with the CIS Benchmarks. Images are rebuilt weekly so that they include the latest operating system patches. Unnecessary services and packages are removed, containers run as non-root users, and configuration is managed as code and reviewed before deployment.

## 5. Patch management

Security patches are applied according to severity: critical vulnerabilities within 7 days of a fix being available, high within 30 days, medium within 90 days. Emergency patches can be deployed the same day.

## 6. Vulnerability management

- Automated vulnerability scanning of all internet-facing systems and container images runs weekly.
- Every pull request runs static application security testing (SAST) and dependency scanning in the CI/CD pipeline; builds with critical findings cannot be merged.
- An independent third-party penetration test of the application and infrastructure is performed every year. The most recent test was completed in October 2025; all high and critical findings were remediated and verified by retest. A summary letter is available to customers under NDA.
- Remediation SLAs: critical 7 days, high 30 days, medium 90 days, low best effort.

## 7. Logging and monitoring

Security-relevant events (authentication, privilege changes, access to customer data, administrative actions and infrastructure changes) are collected in a central logging platform. Logs are retained for 12 months: 90 days searchable online and the rest in archive storage. Log storage is write-once (object lock), and only the security team can read the archive, so logs cannot be modified or deleted. Automated alerts for suspicious activity, such as repeated failed logins, privilege escalation or unusual data access, notify the on-call engineer 24/7.
