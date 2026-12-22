# Incident Response Plan

**Owner:** Head of Information Security · **Version:** 2.2 · **Effective:** 2 January 2026

## 1. Purpose

This plan describes how Acme Software detects, responds to and recovers from security incidents, and how affected customers are informed.

## 2. Severity levels

- **SEV-1**: confirmed unauthorized access to customer data, or a complete outage.
- **SEV-2**: suspected compromise, or major degradation of the service.
- **SEV-3**: limited impact, no customer data involved.

## 3. Response process

1. **Detect and report**: alerts, staff reports or customer reports go to the on-call security engineer, available 24/7.
2. **Triage**: the incident commander assigns a severity within 1 hour.
3. **Contain**: isolate affected systems and revoke compromised credentials.
4. **Eradicate and recover**: remove the cause and restore normal service from known-good state.
5. **Post-incident review**: a written, blameless review within 10 business days, with tracked follow-up actions.

## 4. Customer notification

If an incident affects customer data, Acme Software notifies affected customers without undue delay and in any case within 72 hours of confirming the incident. The notification describes what happened, which data was affected, the measures taken and a contact person. Customers' security contacts are notified by email and the status page is updated.

## 5. Testing

The plan is tested at least once a year through a tabletop exercise with engineering, security, support and management. The latest exercise took place in November 2025. Lessons learned are used to update this plan.

## 6. Evidence

Logs and evidence related to an incident are preserved for at least 12 months.
