# ASTRA 1.0.0 — Database Deployment & Data Preservation Guide

## 1. Separation of Concerns
ASTRA strictly separates:
- **Application Binaries & Bundled JRE**: `C:\astra\dist\ASTRA\`
- **User Configuration & PostgreSQL Data**: `%USERPROFILE%\.astra\` (`pgdata`, `db.properties`, `cache`, `downloads`)
- **Credentials**: Never embedded in `ASTRA.exe` or application JARs.

## 2. Deployment Scenarios
### A. Existing Machine with Populated Database
- Keep `%USERPROFILE%\.astra\pgdata` untouched.
- Ensure PostgreSQL 16 is running on `127.0.0.1:5432` and launch `ASTRA.exe`.

### B. Fresh Windows Machine Without Existing Database
1. Install PostgreSQL 16 (or copy portable `pg16`), create database `astra`, and configure `%USERPROFILE%\.astra\db.properties`:
   ```properties
   db.url=jdbc:postgresql://127.0.0.1:5432/astra
   db.user=postgres
   db.password=<your_authorized_password>
   ```
2. On first connection, `MigrationRunner.migrate(conn)` automatically initializes all 21 schema tables safely.

### C. Backup & Transfer Procedure (No Multi-GB Installer Bloat)
```cmd
pg_dump -h 127.0.0.1 -U postgres -Fc astra > astra_backup.dump
pg_restore -h 127.0.0.1 -U postgres -d astra astra_backup.dump
```
