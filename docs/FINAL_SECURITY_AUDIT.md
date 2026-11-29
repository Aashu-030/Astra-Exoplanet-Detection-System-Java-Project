# ASTRA NEXUS Phase 6 Final Security Audit

**Audit Date**: 2026-11-29  
**Release Candidate**: Phase 6 (`f1b6fb0` -> Phase 6)  
**Scanner**: Maven `dependency:list` + live **OSV.dev** API (`api.osv.dev/v1/query`), plus static source secret & pattern scan.

---

## 1. Software Bill of Materials (SBOM) & Vulnerability Findings

Full resolved dependency inventory is archived in [sbom_deps.txt](sbom_deps.txt).

| Dependency | Version | License | OSV.dev Status | Notes / Mitigation |
|---|---|---|---|---|
| `org.postgresql:postgresql` | `42.7.14` | BSD-2-Clause | **0 vulnerabilities** | TLS-capable, `PreparedStatement` only. |
| `org.apache.pdfbox:pdfbox` (+ `fontbox`, `pdfbox-io`) | `3.0.3` | Apache-2.0 | **0 vulnerabilities** | Used solely for outbound PDF report generation. |
| `gov.nasa.gsfc.heasarc:nom-tam-fits` | `1.19.0` | Public Domain / Unlicense | **0 vulnerabilities** | Bounded by `MAX_FILE_BYTES` & `NumericalBoundsValidator`. |
| `org.openjfx:javafx-*` | `21.0.2` | GPL-2.0-with-classpath | **0 vulnerabilities** | Desktop UI toolkit. |
| `org.slf4j:slf4j-api` | `2.0.12` | MIT | **0 vulnerabilities** | Logging facade. |
| `commons-logging:commons-logging` | `1.3.3` | Apache-2.0 | **0 vulnerabilities** | Transitive from PDFBox. |
| `ch.qos.logback:logback-classic` / `logback-core` | `1.5.3` -> **`1.5.25`** | EPL-1.0 / LGPL-2.1 | **Upgraded** (`1.5.3` had 6 advisories; `1.5.25` resolves 4, leaving `GHSA-jhq6-gfmj-v8fx`, `GHSA-p47f-322f-whfh`) | Remaining 2 advisories affect untrusted `SocketReceiver` / `Janino` XML config features **not used** by ASTRA. |

**Scanner Limitations**: OSV.dev checks Maven coordinates against published GHSA/CVE records; native OS libraries (e.g. Windows GPU/JavaFX graphics drivers) are outside Maven SBOM scope.

---

## 2. Application Security Controls Verification

1. **SQL Injection Prevention**: `AstraRepository` uses `PreparedStatement` parameterized queries exclusively, bounded `LIMIT` (`<= 500`), and `setQueryTimeout(15s)`. Tested against `' ; DROP TABLE analysis_sessions; --` in `PostgreSqlPersistenceIntegrationTest`.
2. **Least-Privilege Credentials & Secret Hygiene**: No hardcoded passwords or API keys in repository (`Select-String` secret scan clean). PostgreSQL credentials are read from `ASTRA_DB_*` / `PG*` env vars or `%USERPROFILE%\.astra\db.properties` for least-privilege role `astra_app` (`NOSUPERUSER NOCREATEDB NOCREATEROLE`), bound strictly to `127.0.0.1:5432`.
3. **SSRF, HTTPS & Redirect Protection**: `SecureNetworkPolicy` enforces HTTPS-only on official NASA/STScI/Astrometry domains (`archive.stsci.edu`, `mast.stsci.edu`, `stpubdata.s3.us-east-1.amazonaws.com`, `exoplanetarchive.ipac.caltech.edu`, `heasarc.gsfc.nasa.gov`, `mastweb.stsci.edu`, `nova.astrometry.net`), blocks private/loopback DNS targets, and validates every HTTP redirect hop with `Redirect.NEVER`.
4. **Path Traversal & Resource Exhaustion**: `SecurePathValidator` rejects `..`, `/`, `\`, and unapproved extensions; `NumericalBoundsValidator` bounds array sizes and rejects `NaN`/`Infinity`; `ManagedFileCacheService` verifies SHA-256 + byte size and detects 1-byte corruption.
5. **CSV Formula Injection**: `SurveyResultExporter` neutralizes leading `=`, `+`, `-`, `@`, `\t`, `\r` characters by prefixing `'` inside quoted CSV cells (verified in `Phase6ReleaseAndPdfTest`).
6. **Third-Party Consent**: Astrometry.net blind plate solving remains strictly opt-in via explicit user consent dialog.
