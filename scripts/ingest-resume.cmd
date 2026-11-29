@echo off
setlocal
set JAVA_HOME=C:\Program Files\Java\jdk-27.0.1.0.3
cd /d C:\astra
set TARGET=%1
if "%TARGET%"=="" set TARGET=50000000
.\mvnw.cmd -q compile exec:java -pl astra-storage "-Dexec.mainClass=org.astra.storage.HorizonStandaloneIngestor" "-Dexec.args=resume %TARGET%"
endlocal
