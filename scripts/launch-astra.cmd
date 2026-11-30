@echo off
setlocal
REM ASTRA ELYSIAN Safe Desktop Launcher
REM Leaves any active PostgreSQL or HORIZON ingestion untouched.

set "REPO_ROOT=%~dp0.."
if not defined JAVA_HOME (
    if exist "C:\Program Files\Java\jdk-27.0.1.0.3\bin\java.exe" (
        set "JAVA_HOME=C:\Program Files\Java\jdk-27.0.1.0.3"
    )
)
if defined JAVA_HOME (
    set "PATH=%JAVA_HOME%\bin;%PATH%"
)

pushd "%REPO_ROOT%"
call .\mvnw.cmd -q javafx:run -pl astra-desktop %*
set "EXIT_CODE=%ERRORLEVEL%"
popd
exit /b %EXIT_CODE%
