# Security Policy

## Supported Versions

Only the latest active development release branch is supported with security updates.

| Version | Supported          |
| ------- | ------------------ |
| 1.0.x   | :white_check_mark: |
| < 1.0   | :x:                |

## Reporting a Vulnerability

We prioritize the security and scientific integrity of ASTRA. If you discover a security vulnerability or algorithmic integrity flaw:

1. **Do not disclose the issue publicly.** Do not open a public GitHub issue or post findings to public forums.
2. Submit your report directly to the security lead via email at `security@astra-project.org` (or directly to repository maintainers).
3. Include the following details in your report:
   - Affected module(s) (e.g. `astra-core`, `astra-astronomy`, `astra-storage`).
   - Detailed description of the vulnerability and attack scenario (e.g., Path Traversal, Resource Exhaustion, SSRF, Deserialization, SQL Injection).
   - Proof of Concept (PoC) code or reproducible steps.
   - Recommended remediation if available.
4. Maintainers will acknowledge receipt within 48 hours and provide a remediation timeline.

## Threat Assessment Scope

In scope:
- Remote code execution through malformed FITS or CSV files.
- Path traversal and arbitrary file read/write via untrusted target identifiers or paths.
- Server-Side Request Forgery (SSRF) and credential leakage in remote archive queries.
- SQL injection in PostgreSQL persistence layer.
- Resource exhaustion (DoS) via oversized time series or algorithmic parameter explosions.
- Dependency supply-chain compromise.

Out of scope:
- Attacks requiring physical device compromise or existing system administrator privileges.
- Denial of service against remote third-party NASA services.
