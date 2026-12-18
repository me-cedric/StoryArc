## ADDED Requirements

### Requirement: Kavita certificate trust

The app SHALL apply to a Kavita server the same certificate rule that it applies to an OPDS
catalogue. The system SHALL decide first. The reader MAY overrule it for one certificate on one
host, after the app shows the fingerprint and a warning.

The app SHALL NOT trust a user-installed certificate authority for the whole app, and SHALL NOT
accept an untrusted certificate that the reader did not pin.

#### Scenario: Server with a private certificate
- **WHEN** a user adds a Kavita server whose certificate the system does not trust
- **THEN** the app shows the certificate fingerprint and a warning, and offers to pin that certificate
- **AND** the app sends no request, and so no API key, before the certificate is pinned

#### Scenario: Pin accepted
- **WHEN** the user pins the certificate
- **THEN** the app retries the connection and, on success, saves the source
- **AND** every later request to that host, including reading-progress sync, accepts that one certificate

#### Scenario: Certificate changes
- **WHEN** the server later presents a different untrusted certificate
- **THEN** the app refuses the connection and does not use the earlier pin for the new certificate

#### Scenario: Certificate the system trusts
- **WHEN** the server presents a certificate that the system trusts
- **THEN** the app shows no certificate question
