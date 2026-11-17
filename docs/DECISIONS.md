# Architectural Decision Records (ADR)

## ADR-001: Pinned Apache Maven Wrapper vs. System-wide Installation
- **Status**: Accepted
- **Context**: The user environment had no Maven installed on the system PATH. Installing software system-wide modifies global system configurations.
- **Decision**: Pinned Apache Maven Wrapper (`mvnw` / `mvnw.cmd`) version 3.9.9 was bundled directly within `C:\astra`.
- **Consequences**: Builds are fully reproducible across any machine with Java installed, without requiring administrative rights or persistent environment variable modifications.

## ADR-002: Project Relocation Outside OneDrive
- **Status**: Accepted
- **Context**: The user's default workspace was located on OneDrive (`c:\Users\aarus\OneDrive\Desktop\java project`). Maven multi-module builds generate thousands of transient compilation targets and `.class` files in `target/` directories, leading to file-lock conflicts, network sync overhead, and potential compilation failures.
- **Decision**: Initialized the project at `C:\astra`, cleanly separated from OneDrive and preserving existing Python code in the original desktop directory.
- **Consequences**: High build I/O performance, zero cloud sync interference, and preservation of existing user workspaces.

## ADR-003: Java LTS Target (Java 21 Release Flag on Java 27 Runtime)
- **Status**: Accepted
- **Context**: The host machine has Oracle JDK 27.0.1 installed. Java 21 is the current long-term-support (LTS) release with stable, validated ecosystem support (JavaFX, Maven plugins, scientific libraries).
- **Decision**: Configured `maven.compiler.release` to `21`. JavaFX 21.0.2 dependencies are paired with the compiler release standard.
- **Consequences**: Ensures backward compatibility with Java 21 LTS while compiling cleanly on modern JDKs (JDK 21 through JDK 27).

## ADR-004: Strict Decoupling of Scientific Engine from GUI
- **Status**: Accepted
- **Context**: Research reproducibility requires batch pipeline executions in headless servers or cluster nodes without requiring graphical display environments.
- **Decision**: `astra-core`, `astra-astronomy`, `astra-validation`, and `astra-storage` have zero dependencies on JavaFX or `astra-desktop`.
- **Consequences**: All scientific calculations, FITS parsing, validation tests, and batch analyses can run via `astra-cli` and automated test harnesses in headless CI/CD environments.
