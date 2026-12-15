@echo off
rem Runs the PurplePlatypus command-line exporter from a source build.
rem
rem   scripts\purpleplatypus-export.bat -i input.md -o output.html --self-contained
rem
rem Uses the jar built by "mvn package" (app\target\PurplePlatypus-*.jar), or the jar
rem named by PURPLEPLATYPUS_JAR. Java 21 or later is taken from JAVA_HOME, else PATH.
rem Installed copies of PurplePlatypus include purpleplatypus-export.exe, which needs
rem neither this script nor a separate Java.
setlocal EnableDelayedExpansion

set "JAR=%PURPLEPLATYPUS_JAR%"
if not defined JAR (
  for %%F in ("%~dp0..\app\target\PurplePlatypus-*.jar") do (
    set "NAME=%%~nxF"
    if /i not "!NAME:~0,9!"=="original-" if not defined JAR set "JAR=%%~fF"
  )
)
if not defined JAR (
  echo purpleplatypus-export: PurplePlatypus jar not found; run "mvn package" first or set PURPLEPLATYPUS_JAR 1>&2
  exit /b 1
)
if not exist "%JAR%" (
  echo purpleplatypus-export: jar not found: %JAR% 1>&2
  exit /b 1
)

if defined JAVA_HOME (
  set "JAVA=%JAVA_HOME%\bin\java.exe"
) else (
  set "JAVA=java"
)

rem Newer JDKs warn about JavaFX's native-library loading and its use of
rem sun.misc.Unsafe; allow both. The Unsafe option only exists from JDK 23.
set "EXTRA=--enable-native-access=ALL-UNNAMED"
set "JMAJOR=0"
for /f "tokens=3" %%V in ('"%JAVA%" -version 2^>^&1 ^| findstr /i "version"') do set "JVER=%%~V"
if defined JVER for /f "delims=." %%M in ("%JVER%") do set "JMAJOR=%%M"
if %JMAJOR% GEQ 23 set "EXTRA=%EXTRA% --sun-misc-unsafe-memory-access=allow"

"%JAVA%" %EXTRA% --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util=ALL-UNNAMED ^
  -cp "%JAR%" com.glowingcat.ExportCli %*
exit /b %ERRORLEVEL%
