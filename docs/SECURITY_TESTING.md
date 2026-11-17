# ASTRA Security Testing Guide & Verification Suite

## 1. Automated Security Test Matrix

ASTRA incorporates automated defensive tests directly within the Maven test lifecycle (`mvnw clean test`). Adversarial and boundary test cases are executed automatically alongside functional unit tests.

### Test Coverage Summary:

| Test Suite | Class Tested | Covered Security Vectors |
| :--- | :--- | :--- |
| `SecurePathValidatorTest` | `SecurePathValidator` | - Path traversal sequences (`../`, `..\`)<br>- Null byte injection (`\0`)<br>- Device name and illegal characters (`:`, `*`, `?`)<br>- Unapproved extensions (`.sh`, `.exe`)<br>- Out-of-bounds child resolution (`resolveSecureChild`)<br>- Empty and oversized file bounds |
| `NumericalBoundsValidatorTest` | `NumericalBoundsValidator` | - `NaN` in timestamps, flux, and errors<br>- `+Infinity` / `-Infinity` values<br>- Non-monotonic time sequences (scrambled time series)<br>- Excessive allocation sizes exceeding thresholds<br>- Zero and negative array dimensions |
| `SecureNetworkPolicyTest` | `SecureNetworkPolicy` | - Rejection of cleartext `http://`<br>- Rejection of untrusted third-party domains<br>- SSRF attacks against `localhost` and `127.0.0.1`<br>- SSRF attacks against private subnets (`10.0.0.0/8`, `192.168.0.0/16`)<br>- Redirect hijacking to unauthorized hosts |

---

## 2. Supply Chain & Vulnerability Verification

### Maven Wrapper Checksum Verification
- The Maven distribution archive downloaded by `mvnw` is cryptographically validated using official Apache SHA-512 signatures:
  `distributionSha512Sum=8beac8d11ef208f1e2a8df0682b9448a9a363d2ad13ca74af43705549e72e74c9378823bf689287801cbbfc2f6ea9596201d19ccacfdfb682ee8a2ff4c4418ba`
- The wrapper JAR is validated using official SHA-256:
  `wrapperSha256Sum=164E026E01338638E3433E4F6EFBDA52ED9A64A94CED649C3D0BBE02A7C61282`

### Direct & Transitive Dependency Audit
Direct dependencies in ASTRA:
1. `nom-tam-fits:1.19.0` (HEASARC authoritative FITS library).
2. `postgresql:42.7.14` (PostgreSQL JDBC driver — upgraded from `42.7.2` to remediate `GHSA-98qh-xjc8-98pq`).
3. `openjfx:21.0.2` (`javafx-controls`, `javafx-fxml`, `javafx-graphics`).
4. `slf4j-api:2.0.12` & `logback-classic:1.5.3` (Logging).
5. `junit-jupiter:5.10.2` (Testing framework).

**Vulnerability Scan Execution & Findings**:
- **CycloneDX SBOM Generation**: Executed via `org.cyclonedx:cyclonedx-maven-plugin:2.9.1:makeAggregateBom` producing `target/bom.json` and `target/bom.xml` (23 catalogued components).
- **OWASP Dependency-Check Status**: Attempted execution via `org.owasp:dependency-check-maven:13.0.0:check`. The scan could not complete a fresh NVD database synchronization because the unauthenticated NVD API (`services.nvd.nist.gov`) rate-limited / threw `UpdateException`. In accordance with strict engineering rules, we report this OWASP NVD scan as **incomplete**.
- **OSV.dev Automated Vulnerability Audit**: Audited all 23 SBOM components against the authoritative Google OSV.dev vulnerability database (`api.osv.dev/v1/query`).
  - Identified 1 vulnerability in initial baseline: `org.postgresql:postgresql:42.7.2` (`GHSA-98qh-xjc8-98pq`, SCRAM PBKDF2 CPU exhaustion DoS).
  - **Remediation**: Upgraded `org.postgresql:postgresql` to `42.7.14` in `pom.xml` and re-verified against OSV.dev — **0 vulnerabilities found** across all 23 direct and transitive dependencies.
- All dependencies are retrieved directly from Maven Central (`https://repo.maven.apache.org/maven2`).

---

## 3. Future Security Tests (Phases 2–5)

As higher-level modules are developed, the following security suites will be added:
- **Phase 2 (`astra-astronomy`)**: FITS header overflow fuzzing, truncated FITS HDU handling, and mocked HTTP 302 redirect tampering tests.
- **Phase 3 (`astra-core`)**: BLS period search algorithmic boundary tests (extreme frequency spacing, zero-variance flat light curves).
- **Phase 5 (`astra-storage`)**: SQL injection unit tests attempting `OR 1=1`, stacked queries (`; DROP TABLE`), and union-based injection against JDBC statements.
