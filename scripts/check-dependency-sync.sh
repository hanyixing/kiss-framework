#!/usr/bin/env bash
# =============================================================================
# check-dependency-sync.sh — Verify dependency version consistency
# =============================================================================
#
# Checks that pom.xml, Tasks.java, and build.xml all use the same dependency
# versions as defined in dependencies.properties (the single source of truth).
#
# build.gradle loads versions dynamically from dependencies.properties, so it
# cannot drift and is not checked.
#
# Exit codes:
#   0 = all versions are consistent
#   1 = mismatches found
#
# Usage:
#   scripts/check-dependency-sync.sh
# =============================================================================

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"

PROPS_FILE="$PROJECT_ROOT/dependencies.properties"
POM_FILE="$PROJECT_ROOT/pom.xml"
TASKS_FILE="$PROJECT_ROOT/src/main/precompiled/Tasks.java"
BUILDXML_FILE="$PROJECT_ROOT/build.xml"

ERRORS=0
CHECKS=0

# --- Color support ---
if [ -t 1 ]; then
    RED='\033[0;31m'
    GREEN='\033[0;32m'
    YELLOW='\033[1;33m'
    NC='\033[0m'
else
    RED=''
    GREEN=''
    YELLOW=''
    NC=''
fi

pass() {
    CHECKS=$((CHECKS + 1))
    echo -e "  ${GREEN}OK${NC}   $1"
}

fail() {
    CHECKS=$((CHECKS + 1))
    ERRORS=$((ERRORS + 1))
    echo -e "  ${RED}FAIL${NC} $1"
}

info() {
    echo -e "${YELLOW}$1${NC}"
}

# --- Load dependencies.properties into associative array ---
declare -A PROPS
while IFS='=' read -r key value; do
    # Skip comments and blank lines
    [[ "$key" =~ ^[[:space:]]*# ]] && continue
    [[ -z "$key" ]] && continue
    key=$(echo "$key" | tr -d '\r' | xargs)
    value=$(echo "$value" | tr -d '\r' | xargs)
    [[ -n "$key" && -n "$value" ]] && PROPS["$key"]="$value"
done < "$PROPS_FILE"

echo "Loaded ${#PROPS[@]} version entries from dependencies.properties"
echo ""

# =============================================================================
# Check 1: pom.xml <properties> match dependencies.properties
# =============================================================================
info "Checking pom.xml <properties> section..."

# Mapping: pom.xml property name -> dependencies.properties key
declare -A POM_MAP
POM_MAP["c3p0.version"]="com.mchange.c3p0.version"
POM_MAP["groovy.version"]="org.apache.groovy.groovy.version"
POM_MAP["jakarta.servlet-api.version"]="jakarta.servlet.jakarta.servlet-api.version"
POM_MAP["log4j-core.version"]="org.apache.logging.log4j.log4j-core.version"
POM_MAP["log4j-api.version"]="org.apache.logging.log4j.log4j-api.version"
POM_MAP["mchange-commons-java.version"]="com.mchange.mchange-commons-java.version"
POM_MAP["mssql-jdbc.version"]="com.microsoft.sqlserver.mssql-jdbc.version"
POM_MAP["postgresql.version"]="org.postgresql.postgresql.version"
POM_MAP["slf4j-api.version"]="org.slf4j.slf4j-api.version"
POM_MAP["slf4j-simple.version"]="org.slf4j.slf4j-simple.version"
POM_MAP["sqlite-jdbc.version"]="org.xerial.sqlite-jdbc.version"
POM_MAP["jquery.version"]="org.webjars.bower.jquery.version"
POM_MAP["pdfbox.version"]="org.apache.pdfbox.pdfbox.version"
POM_MAP["fontbox.version"]="org.apache.pdfbox.fontbox.version"
POM_MAP["pdfbox-io.version"]="org.apache.pdfbox.pdfbox-io.version"
POM_MAP["metadata-extractor.version"]="com.drewnoakes.metadata-extractor.version"
POM_MAP["xmpcore.version"]="com.adobe.xmp.xmpcore.version"
POM_MAP["ojdbc10.version"]="com.oracle.ojdbc.ojdbc10.version"
POM_MAP["junit-jupiter.version"]="org.junit.jupiter.junit-jupiter.version"
POM_MAP["junit-platform-console.version"]="org.junit.platform.junit-platform-console.version"
POM_MAP["apiguardian-api.version"]="org.apiguardian.apiguardian-api.version"
POM_MAP["commons-compress.version"]="org.apache.commons.commons-compress.version"
POM_MAP["commons-io.version"]="commons-io.commons-io.version"
POM_MAP["commons-lang3.version"]="org.apache.commons.commons-lang3.version"
POM_MAP["mysql-connector-java.version"]="mysql.mysql-connector-java.version"

for pom_key in "${!POM_MAP[@]}"; do
    props_key="${POM_MAP[$pom_key]}"
    expected="${PROPS[$props_key]:-}"

    if [[ -z "$expected" ]]; then
        fail "pom: $pom_key -> props key '$props_key' not found in dependencies.properties"
        continue
    fi

    # Extract the value from pom.xml <properties> section
    pom_value=$(grep -oP "<${pom_key}>\K[^<]+" "$POM_FILE" 2>/dev/null | head -1 || true)

    if [[ -z "$pom_value" ]]; then
        fail "pom: <${pom_key}> not found in pom.xml"
    elif [[ "$pom_value" != "$expected" ]]; then
        fail "pom: <${pom_key}> = '$pom_value' but dependencies.properties has '$expected'"
    else
        pass "pom: <${pom_key}> = $pom_value"
    fi
done

echo ""

# =============================================================================
# Check 2: Tasks.java Maven Central URLs use correct versions
# =============================================================================
info "Checking Tasks.java Maven Central URL versions..."

# Mapping: Maven artifact pattern -> dependencies.properties key
# We look for patterns like: maven2/.../VERSION/...-VERSION.jar
declare -A TASKS_MAP
TASKS_MAP["c3p0"]="com.mchange.c3p0.version"
TASKS_MAP["groovy"]="org.apache.groovy.groovy.version"
TASKS_MAP["jakarta.servlet-api"]="jakarta.servlet.jakarta.servlet-api.version"
TASKS_MAP["log4j-core"]="org.apache.logging.log4j.log4j-core.version"
TASKS_MAP["log4j-api"]="org.apache.logging.log4j.log4j-api.version"
TASKS_MAP["mchange-commons-java"]="com.mchange.mchange-commons-java.version"
TASKS_MAP["mssql-jdbc"]="com.microsoft.sqlserver.mssql-jdbc.version"
TASKS_MAP["postgresql"]="org.postgresql.postgresql.version"
TASKS_MAP["slf4j-api"]="org.slf4j.slf4j-api.version"
TASKS_MAP["slf4j-simple"]="org.slf4j.slf4j-simple.version"
TASKS_MAP["sqlite-jdbc"]="org.xerial.sqlite-jdbc.version"
TASKS_MAP["pdfbox/"]="org.apache.pdfbox.pdfbox.version"
TASKS_MAP["fontbox"]="org.apache.pdfbox.fontbox.version"
TASKS_MAP["pdfbox-io"]="org.apache.pdfbox.pdfbox-io.version"
TASKS_MAP["metadata-extractor"]="com.drewnoakes.metadata-extractor.version"
TASKS_MAP["xmpcore"]="com.adobe.xmp.xmpcore.version"
TASKS_MAP["ojdbc10"]="com.oracle.ojdbc.ojdbc10.version"
TASKS_MAP["junit-jupiter/"]="org.junit.jupiter.junit-jupiter.version"
TASKS_MAP["junit-jupiter-params"]="org.junit.jupiter.junit-jupiter-params.version"
TASKS_MAP["junit-jupiter-api"]="org.junit.jupiter.junit-jupiter-api.version"
TASKS_MAP["junit-jupiter-engine"]="org.junit.jupiter.junit-jupiter-engine.version"
TASKS_MAP["apiguardian-api"]="org.apiguardian.apiguardian-api.version"
TASKS_MAP["junit-platform-console/"]="org.junit.platform.junit-platform-console.version"
TASKS_MAP["junit-platform-console-standalone"]="org.junit.platform.junit-platform-console-standalone.version"

for artifact in "${!TASKS_MAP[@]}"; do
    props_key="${TASKS_MAP[$artifact]}"
    expected="${PROPS[$props_key]:-}"

    if [[ -z "$expected" ]]; then
        fail "tasks: $artifact -> props key '$props_key' not found"
        continue
    fi

    # Check if the expected version appears in a Maven URL context for this artifact
    # Look for patterns like: artifact/VERSION/ or artifact-VERSION
    if grep -q "${artifact}/${expected}/" "$TASKS_FILE" 2>/dev/null || \
       grep -q "${artifact}-${expected}" "$TASKS_FILE" 2>/dev/null || \
       grep -q "${artifact}.version\")" "$TASKS_FILE" 2>/dev/null; then
        pass "tasks: $artifact uses version $expected"
    else
        # Check if it's using a variable that's loaded from properties
        if grep -q "v(\"${props_key}\")" "$TASKS_FILE" 2>/dev/null; then
            pass "tasks: $artifact uses v(\"${props_key}\")"
        else
            fail "tasks: $artifact - version $expected not found in URL or v() call"
        fi
    fi
done

echo ""

# =============================================================================
# Check 3: build.xml bootstrap JARs reference properties
# =============================================================================
info "Checking build.xml bootstrap JAR references..."

# Check that build.xml uses property references, not hardcoded versions
CC_VER="${PROPS['org.apache.commons.commons-compress.version']}"
CIO_VER="${PROPS['commons-io.commons-io.version']}"
CL3_VER="${PROPS['org.apache.commons.commons-lang3.version']}"

# Verify property file loading
if grep -q 'property file="dependencies.properties"' "$BUILDXML_FILE" 2>/dev/null; then
    pass "build.xml: loads dependencies.properties"
else
    fail "build.xml: does not load dependencies.properties"
fi

# Verify no hardcoded bootstrap JAR versions remain
if grep -q "commons-compress-[0-9]" "$BUILDXML_FILE" 2>/dev/null; then
    fail "build.xml: still has hardcoded commons-compress version"
else
    pass "build.xml: no hardcoded commons-compress version"
fi

if grep -q "commons-io-[0-9]" "$BUILDXML_FILE" 2>/dev/null; then
    fail "build.xml: still has hardcoded commons-io version"
else
    pass "build.xml: no hardcoded commons-io version"
fi

if grep -q "commons-lang3-[0-9]" "$BUILDXML_FILE" 2>/dev/null; then
    fail "build.xml: still has hardcoded commons-lang3 version"
else
    pass "build.xml: no hardcoded commons-lang3 version"
fi

echo ""

# =============================================================================
# Check 4: bld and bld.cmd read from dependencies.properties
# =============================================================================
info "Checking bld and bld.cmd shell scripts..."

BLD_FILE="$PROJECT_ROOT/bld"
BLD_CMD_FILE="$PROJECT_ROOT/bld.cmd"

if grep -q 'dependencies.properties' "$BLD_FILE" 2>/dev/null; then
    pass "bld: reads from dependencies.properties"
else
    fail "bld: does not read from dependencies.properties"
fi

if grep -q 'dependencies.properties' "$BLD_CMD_FILE" 2>/dev/null; then
    pass "bld.cmd: reads from dependencies.properties"
else
    fail "bld.cmd: does not read from dependencies.properties"
fi

# Verify no hardcoded bootstrap JAR versions remain in shell scripts
if grep -q "commons-compress-[0-9]" "$BLD_FILE" 2>/dev/null; then
    fail "bld: still has hardcoded commons-compress version"
else
    pass "bld: no hardcoded commons-compress version"
fi

if grep -q "commons-compress-[0-9]" "$BLD_CMD_FILE" 2>/dev/null; then
    fail "bld.cmd: still has hardcoded commons-compress version"
else
    pass "bld.cmd: no hardcoded commons-compress version"
fi

echo ""

# =============================================================================
# Check 5: build.gradle loads from dependencies.properties
# =============================================================================
info "Checking build.gradle..."

GRADLE_FILE="$PROJECT_ROOT/build.gradle"

if grep -q 'dependencies.properties' "$GRADLE_FILE" 2>/dev/null; then
    pass "build.gradle: loads from dependencies.properties"
else
    fail "build.gradle: does not load from dependencies.properties"
fi

# Verify no hardcoded version strings remain (look for common patterns)
hardcoded=$(grep -cP ":\d+\.\d+[\.\d]*['\"]" "$GRADLE_FILE" 2>/dev/null || true)
if [[ "$hardcoded" -gt 0 ]]; then
    fail "build.gradle: has $hardcoded hardcoded version string(s)"
else
    pass "build.gradle: no hardcoded version strings"
fi

echo ""

# =============================================================================
# Summary
# =============================================================================
echo "=============================="
echo "Checked $CHECKS items"
if [[ $ERRORS -eq 0 ]]; then
    echo -e "${GREEN}All dependency versions are in sync.${NC}"
    exit 0
else
    echo -e "${RED}$ERRORS mismatch(es) found!${NC}"
    echo "Update dependencies.properties and ensure all build files match."
    exit 1
fi
