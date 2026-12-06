@echo off
setlocal EnableExtensions EnableDelayedExpansion

cd /d "%~dp0"

set "MVN_CMD="

rem 1. Maven Wrapper in project root
if exist "%~dp0mvnw.cmd" (
    set "MVN_CMD=%~dp0mvnw.cmd"
)

rem 2. Maven on PATH
if not defined MVN_CMD (
    where mvn >nul 2>nul
    if !errorlevel! equ 0 (
        set "MVN_CMD=mvn"
    )
)

rem 3. MAVEN_HOME / M2_HOME
if not defined MVN_CMD if defined MAVEN_HOME (
    if exist "%MAVEN_HOME%\bin\mvn.cmd" (
        set "MVN_CMD=%MAVEN_HOME%\bin\mvn.cmd"
    )
)
if not defined MVN_CMD if defined M2_HOME (
    if exist "%M2_HOME%\bin\mvn.cmd" (
        set "MVN_CMD=%M2_HOME%\bin\mvn.cmd"
    )
)

rem 4. Bundled Maven inside JetBrains IntelliJ IDEA installations
if not defined MVN_CMD (
    for %%B in ("%ProgramFiles%\JetBrains" "%LOCALAPPDATA%\Programs") do (
        if not defined MVN_CMD if exist "%%~B" (
            for /d %%I in ("%%~B\IntelliJ IDEA*") do (
                if not defined MVN_CMD (
                    if exist "%%~I\plugins\maven-plugin\lib\maven3\bin\mvn.cmd" (
                        set "MVN_CMD=%%~I\plugins\maven-plugin\lib\maven3\bin\mvn.cmd"
                    ) else if exist "%%~I\plugins\maven\lib\maven3\bin\mvn.cmd" (
                        set "MVN_CMD=%%~I\plugins\maven\lib\maven3\bin\mvn.cmd"
                    ) else (
                        for /d %%P in ("%%~I\plugins\maven*") do (
                            if not defined MVN_CMD if exist "%%~P\lib\maven3\bin\mvn.cmd" (
                                set "MVN_CMD=%%~P\lib\maven3\bin\mvn.cmd"
                            )
                        )
                    )
                )
            )
        )
    )
)

if not defined MVN_CMD (
    echo [ERROR] Apache Maven was not found.
    echo Install Maven 3.9+ and add it to PATH, set MAVEN_HOME, or install IntelliJ IDEA.
    pause
    exit /b 1
)

if /i "%MVN_CMD%"=="mvn" (
    call mvn javafx:run %*
) else (
    call "%MVN_CMD%" javafx:run %*
)
set "EXIT_CODE=%errorlevel%"

if %EXIT_CODE% neq 0 (
    echo.
    echo Application exited with error code %EXIT_CODE%.
    pause
)

exit /b %EXIT_CODE%
