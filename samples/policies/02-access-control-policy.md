# Access Control Policy

**Owner:** Head of Information Security · **Version:** 2.4 · **Effective:** 2 January 2026

## 1. Principles

Access is granted on a least-privilege and need-to-know basis. Every person receives only the minimum access required for their role, for the shortest time necessary. Access to production systems is limited to the on-call engineering group and the security team.

## 2. Requesting and granting access

Access is requested through the internal ticketing system and must be approved by the requester's manager and by the system owner. Production access additionally requires approval from the CTO or the Head of Information Security. Standard access is assigned through role-based groups in our identity provider; individual exceptions are not allowed.

## 3. Authentication

- Single sign-on through our identity provider is mandatory for all internal tools.
- Multi-factor authentication (MFA) is required for all employees on every system, and always for administrative access, cloud console access, VPN and source code hosting. Phishing-resistant methods (FIDO2 security keys) are mandatory for administrators.
- Passwords must be at least 14 characters long. Passwords are checked against lists of breached passwords and are not forced to rotate periodically, in line with NIST SP 800-63B. A company password manager is provided to all staff.

## 4. Shared and generic accounts

Shared, generic or anonymous user accounts are prohibited. Every action must be traceable to an individual. Service accounts used by applications are owned by a named engineer, cannot be used for interactive login, and their credentials are stored in the secrets manager.

## 5. Access reviews

System owners review all user access to production systems and customer data every quarter. Access to other internal systems is reviewed every six months. Reviews are recorded, and any access that is no longer needed is removed within five business days.

## 6. Joiners, movers and leavers

- Access for new joiners is created only after the signed contract and confidentiality agreement are received.
- When an employee changes role, access from the previous role is removed within five business days.
- When an employee or contractor leaves, all accounts are disabled on their last working day and in any case within 24 hours, triggered automatically from the HR system. Company devices are returned and wiped.

## 7. Privileged access

Administrative privileges are granted just-in-time for a limited period (maximum 8 hours) through an approval workflow, and every privileged session is logged.
