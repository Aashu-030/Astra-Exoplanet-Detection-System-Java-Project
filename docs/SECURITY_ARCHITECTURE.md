# ASTRA Security Architecture

## 1. Executive Summary & Security Model

ASTRA (Astronomical Signal & Transit Research Analyzer) is designed to process external scientific data while operating in untrusted or multi-user workstation environments. Because scientific software frequently ingests astronomical observations from public archives or third-party collaborators, ASTRA treats **all external data files, target identifiers, and remote HTTP responses as untrusted**.

ASTRA enforces a multi-tier defense-in-depth model across five architectural boundaries:
1. **Supply Chain & Build Integrity**: Pinned cryptographic validation of build tools and pinned dependencies.
2. **File Ingestion Security**: Path sanitization, strict extension filtering, bounded file size and record counts.
3. **Network Isolation**: Whitelisted HTTPS communication strictly to verified NASA/MAST hosts, loopback/private IP blocking (anti-SSRF), and redirect inspection.
4. **Data Model Integrity**: Strict physical bounds validation, NaN/Infinity detection, monotonic timestamp enforcement, and bounded memory allocations.
5. **Persistence Hardening**: Parameterized queries via JDBC `PreparedStatement`, least-privilege role boundaries, and localhost isolation.

---

## 2. Trust Boundaries & Data Flow

```
   [Untrusted External Sources]
   (NASA MAST, Caltech TAP, Third-party FITS/CSV)
               │
               ▼  (Strict Network Policy: TLS 1.3/HTTPS, Host Whitelist)
   ┌────────────────────────────────────────────────────────┐
   │ ASTRA Network Boundary (SecureNetworkPolicy)           │
   │ - Blocks non-HTTPS, unapproved hosts, private subnets  │
   │ - Validates redirect targets and restricts port 443    │
   └───────────────────────────┬────────────────────────────┘
                               │
                               ▼
   ┌────────────────────────────────────────────────────────┐
   │ Ingestion & File System Boundary (SecurePathValidator) │
   │ - Filename validation (no traversal ../, control chars)│
   │ - Approved extensions (.fits, .csv)                    │
   │ - Path escape validation (resolveSecureChild)          │
   │ - File size threshold enforcement (max byte limits)    │
   └───────────────────────────┬────────────────────────────┘
                               │
                               ▼
   ┌────────────────────────────────────────────────────────┐
   │ Scientific Core Boundary (NumericalBoundsValidator)   │
   │ - Dimension safety checks against integer overflow     │
   │ - Array size caps (MAX_TIME_SERIES_POINTS = 5,000,000) │
   │ - Rejection of NaN, Infinity, and non-monotonic time   │
   │ - Defensive array copying (Immutability guarantee)     │
   └───────────────────────────┬────────────────────────────┘
                               │
                               ▼
   ┌────────────────────────────────────────────────────────┐
   │ Persistence Boundary (PostgreSQL Layer)                │
   │ - 100% Parameterized queries via PreparedStatement     │
   │ - Zero dynamic SQL string concatenation                │
   │ - Localhost-only database endpoints by default         │
   │ - Explicit credential separation via environment/vault │
   └────────────────────────────────────────────────────────┘
```

---

## 3. Implemented Security Controls

### Control 1: Path Traversal & File System Armor (`SecurePathValidator`)
- **Location**: `org.astra.core.security.SecurePathValidator`
- **Mechanism**:
  - Validates all bare filenames against path separators (`/`, `\`), null bytes (`\0`), traversal tokens (`..`), and forbidden characters.
  - Enforces canonical resolution using `.normalize()` and verifies that child paths do not escape designated workspace directories.
  - Enforces regular file checks to prevent opening device nodes (e.g. `COM1`, `/dev/urandom`) and caps readable file sizes.

### Control 2: Scientific Memory & Numerical Integrity (`NumericalBoundsValidator`)
- **Location**: `org.astra.core.security.NumericalBoundsValidator`
- **Mechanism**:
  - Guards against memory exhaustion attacks by checking requested array allocations against safe maximum bounds before allocating heap buffers.
  - Iterates across incoming time series to block `NaN`, `+Infinity`, `-Infinity`, and negative flux error variances.
  - Verifies that time coordinates are strictly monotonic, preventing algorithmic deadlocks or division-by-zero during phase-folding.

### Control 3: NASA Endpoint Policy & SSRF Prevention (`SecureNetworkPolicy`)
- **Location**: `org.astra.astronomy.security.SecureNetworkPolicy`
- **Mechanism**:
  - Explicitly restricts remote connections to official NASA/STScI archives: `archive.stsci.edu`, `mast.stsci.edu`, `exoplanetarchive.ipac.caltech.edu`, `heasarc.gsfc.nasa.gov`, and `mastweb.stsci.edu`.
  - Rejects cleartext `http://` protocols outright.
  - Enforces private IP and localhost blocking to eliminate Server-Side Request Forgery (SSRF) into local networks.
  - Validates HTTP redirect targets through the same security filters before following.

### Control 4: Supply Chain Verification
- **Mechanism**:
  - Maven Wrapper configured with official SHA-512 distribution verification (`distributionSha512Sum=8beac8d11...`).
  - Maven Wrapper bootstrap JAR verified with SHA-256 (`164E026E...`).
  - Pinned, authoritative dependencies from Maven Central.
