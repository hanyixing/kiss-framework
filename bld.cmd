@echo off
setlocal

set SRC1=src\main\precompiled\Tasks.java
set CLASS1=work\exploded\WEB-INF\classes\Tasks.class
set SRC2=src\main\core\org\kissweb\BuildUtils.java
set CLASS2=work\exploded\WEB-INF\classes\org\kissweb\BuildUtils.class

rem Shared third-party jars (single definition point; keep in sync with libs\,
rem pom.xml, build.xml, and bld).
set COMMONS_CP=libs\commons-compress-1.27.1.jar;libs\commons-io-2.16.1.jar;libs\commons-lang3-3.18.0.jar

rem Compare timestamps
set BUILD=false
for %%F in ("%SRC1%") do set SRC1_TIME=%%~tF
for %%F in ("%CLASS1%") do set CLASS1_TIME=%%~tF
if "%SRC1_TIME%" GTR "%CLASS1_TIME%" set BUILD=true

for %%F in ("%SRC2%") do set SRC2_TIME=%%~tF
for %%F in ("%CLASS2%") do set CLASS2_TIME=%%~tF
if "%SRC2_TIME%" GTR "%CLASS2_TIME%" set BUILD=true

if "%BUILD%"=="true" (
    echo Building the builder
    if not exist work\exploded\WEB-INF\classes (
        mkdir work\exploded\WEB-INF\classes
    )
    javac -cp "%COMMONS_CP%" %SRC1% %SRC2% -d work\exploded\WEB-INF\classes
)

java -cp "work\exploded\WEB-INF\classes;%COMMONS_CP%" -Dsun.security.pkcs11.enable-solaris=false Tasks %*
