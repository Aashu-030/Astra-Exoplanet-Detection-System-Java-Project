@echo off
setlocal EnableExtensions EnableDelayedExpansion
REM ============================================================================
REM ASTRA Desktop Launcher (Repository Root)
REM Safely resolves JDK, preserves environment, and launches astra-desktop
REM without restarting PostgreSQL or starting duplicate HORIZON ingestion.
REM ============================================================================

set "REPO_ROOT=%~dp0"
if "%REPO_ROOT:~-1%"=="\" set "REPO_ROOT=%REPO_ROOT:~0,-1%"

REM 1. Validate or discover JDK (Java 21+)
set "RESOLVED_JAVA="
if defined JAVA_HOME (
    if exist "%JAVA_HOME%\bin\java.exe" (
        set "RESOLVED_JAVA=%JAVA_HOME%"
    ) else (
        echo [ASTRA] Warning: JAVA_HOME points to an invalid path: "%JAVA_HOME%"
        echo [ASTRA] Attempting automatic JDK discovery...
    )
)

if not defined RESOLVED_JAVA (
    if exist "C:\Program Files\Java\jdk-27.0.1.0.3\bin\java.exe" (
        set "RESOLVED_JAVA=C:\Program Files\Java\jdk-27.0.1.0.3"
    )
)

if not defined RESOLVED_JAVA (
    for /d %%D in ("C:\Program Files\Java\jdk-*") do (
        if exist "%%~fD\bin\java.exe" set "RESOLVED_JAVA=%%~fD"
    )
)

if not defined RESOLVED_JAVA (
    where java.exe >nul 2>&1
    if not errorlevel 1 (
        for /f "delims=" %%J in ('where java.exe') do (
            for %%P in ("%%~dpJ..") do set "RESOLVED_JAVA=%%~fP"
            goto :found_java
        )
    )
)

:found_java
if not defined RESOLVED_JAVA (
    echo [ASTRA] ERROR: No valid Java 21+ JDK installation found.
    echo [ASTRA] Please install JDK 21+ or set JAVA_HOME to a valid JDK directory.
    exit /b 1
)

set "JAVA_HOME=%RESOLVED_JAVA%"
set "PATH=%JAVA_HOME%\bin;%PATH%"

if not exist "%REPO_ROOT%\mvnw.cmd" (
    echo [ASTRA] ERROR: Maven Wrapper not found at "%REPO_ROOT%\mvnw.cmd".
    exit /b 1
)

echo [ASTRA] Launching ASTRA Desktop from "%REPO_ROOT%"
echo [ASTRA] Using JAVA_HOME=%JAVA_HOME%
pushd "%REPO_ROOT%"
call .\mvnw.cmd -q javafx:run -pl astra-desktop %*
set "EXIT_CODE=%ERRORLEVEL%"
popd
if not "%EXIT_CODE%"=="0" (
    echo [ASTRA] Application exited with code %EXIT_CODE%.
)
exit /b %EXIT_CODE%
