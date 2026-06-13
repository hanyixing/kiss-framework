# Dependency Version Synchronization - Implementation Plan

**Status:** Draft
**Created:** 2026-06-13
**Scope:** All Kiss framework build configuration files

---

## Executive Summary

The Kiss framework maintains dependency versions in three independent locations (Tasks.java, pom.xml, build.gradle) with documented discrepancies. This plan introduces a single dependencies.properties file as the source of truth, refactors all three consumers to read from it, adds a verification script and CI workflow, and documents the upgrade process.

---

## Phase 1: Create the Single Source of Truth

### 1.1 Create dependencies.properties

**Location:** Project root (./dependencies.properties)
**Format:** Standard Java .properties
**Key naming:** groupId.artifactId.version

```properties
# Kiss Framework - Unified Dependency Versions
# SINGLE SOURCE OF TRUTH. Read by: Tasks.java, pom.xml, build.gradle.

# ---- Runtime / compile-time dependencies ----
com.mchange.c3p0.version                        = 0.12.0
com.mchange.mchange-commons-java.version        = 0.4.0
org.apache.groovy.groovy.version                = 4.0.28
jakarta.servlet.jakarta.servlet-api.version     = 6.1.0
org.apache.logging.log4j.log4j-core.version     = 2.25.4
org.apache.logging.log4j.log4j-api.version      = 2.25.4
com.microsoft.sqlserver.mssql-jdbc.version      = 12.4.2.jre8
mysql.mysql-connector-java.version              = 9.2.0
com.oracle.ojdbc.ojdbc10.version                = 19.3.0.0
org.postgresql.postgresql.version               = 42.7.11
org.slf4j.slf4j-api.version                     = 1.7.30
org.slf4j.slf4j-simple.version                  = 1.7.30
org.xerial.sqlite-jdbc.version                  = 3.53.1.0
org.webjars.bower.jquery.version                = 3.6.3
org.apache.pdfbox.pdfbox.version                = 3.0.5
org.apache.pdfbox.fontbox.version               = 3.0.5
org.apache.pdfbox.pdfbox-io.version             = 3.0.5
com.drewnoakes.metadata-extractor.version       = 2.19.0
com.adobe.xmp.xmpcore.version                   = 6.1.11
cljsjs.ag-grid-community.version                = 34.0.1

# ---- Test dependencies ----
org.junit.jupiter.junit-jupiter.version         = 5.11.0
org.junit.jupiter.junit-jupiter-params.version  = 5.11.0
org.junit.jupiter.junit-jupiter-api.version     = 5.11.0
org.junit.jupiter.junit-jupiter-engine.version  = 5.11.0
org.apiguardian.apiguardian-api.version         = 1.1.2
org.junit.platform.junit-platform-console.version              = 1.11.0
org.junit.platform.junit-platform-console-standalone.version   = 1.11.0

# ---- Bootstrap dependencies (shipped in libs/) ----
org.apache.commons.commons-compress.version     = 1.27.1
commons-io.commons-io.version                   = 2.16.1
org.apache.commons.commons-lang3.version        = 3.18.0

# ---- Tomcat ----
org.apache.tomcat.version                       = 11.0.12
```

---

## Phase 2: Refactor Tasks.java (bld)

**File:** src/main/precompiled/Tasks.java
**Constraint:** BuildUtils.java MUST NOT be modified.

### 2.1 Add Properties loader

```java
import java.util.Properties;
import java.io.FileInputStream;
import java.io.IOException;

public class Tasks {

    private static Properties loadDependencyVersions() {
        Properties props = new Properties();
        try (FileInputStream fis = new FileInputStream("dependencies.properties")) {
            props.load(fis);
        } catch (IOException e) {
            throw new RuntimeException(
                "FATAL: dependencies.properties not found.", e);
        }
        return props;
    }

    private static final Properties depVersions = loadDependencyVersions();

    private static String v(String key) {
        String val = depVersions.getProperty(key);
        if (val == null)
            throw new RuntimeException(
                "Missing key in dependencies.properties: " + key);
        return val.trim();
    }
```

### 2.2 Replace three existing constants

Before: groovyVer = "4.0.28", postgresqlVer = "42.7.11", tomcatVer = "11.0.12"
After: Use v() lookups from properties file.

### 2.3 Refactor buildForeignDependencies() URLs

All 17 URL entries: replace hardcoded versions with v() calls.

| Line | Artifact | Property Key |
|---|---|---|
| 628 | c3p0 | com.mchange.c3p0.version |
| 629 | groovy | (uses groovyVer) |
| 630 | jakarta.servlet-api | jakarta.servlet.jakarta.servlet-api.version |
| 631 | log4j-core | org.apache.logging.log4j.log4j-core.version |
| 632 | log4j-api | org.apache.logging.log4j.log4j-api.version |
| 633 | mchange-commons-java | com.mchange.mchange-commons-java.version |
| 634 | mssql-jdbc | com.microsoft.sqlserver.mssql-jdbc.version |
| 637 | ojdbc10 | com.oracle.ojdbc.ojdbc10.version |
| 638 | postgresql | (uses postgresqlVer) |
| 639 | slf4j-api | org.slf4j.slf4j-api.version |
| 640 | slf4j-simple | org.slf4j.slf4j-simple.version |
| 641 | sqlite-jdbc | org.xerial.sqlite-jdbc.version |
| 642 | pdfbox | org.apache.pdfbox.pdfbox.version |
| 643 | fontbox | org.apache.pdfbox.fontbox.version |
| 644 | pdfbox-io | org.apache.pdfbox.pdfbox-io.version |
| 645 | metadata-extractor | com.drewnoakes.metadata-extractor.version |
| 646 | xmpcore | com.adobe.xmp.xmpcore.version |
| 653-659 | junit (7 entries) | respective property keys |

### 2.4 Refactor unitTests() JUnit JAR names

Replace hardcoded filenames with v() lookups.

---

## Phase 3: Refactor pom.xml (Maven)

### 3.1 Add properties-maven-plugin

```xml
<plugin>
  <groupId>org.codehaus.mojo</groupId>
  <artifactId>properties-maven-plugin</artifactId>
  <version>1.2.1</version>
  <executions>
    <execution>
      <phase>initialize</phase>
      <goals><goal>read-project-properties</goal></goals>
      <configuration>
        <files>
          <file>${project.basedir}/dependencies.properties</file>
        </files>
      </configuration>
    </execution>
  </executions>
</plugin>
```

### 3.2 Replace all 22 hardcoded version elements

Use ${property.key.version} syntax in each dependency version element.
System-scoped dependencies also need version interpolation in systemPath.

### 3.3 Add missing xmpcore dependency

pom.xml lacks xmpcore (present in Tasks.java).

### 3.4 Update antrun-plugin bootstrap JAR paths (~60 occurrences)

Replace hardcoded paths with property-interpolated paths.

---

## Phase 4: Refactor build.gradle (Gradle)

### 4.1 Load properties into ext

```groovy
def depProps = new Properties()
file("${rootDir}/dependencies.properties").withInputStream { depProps.load(it) }
depProps.each { k, val -> ext.set(k, val) }
```

### 4.2 Replace all 16 hardcoded versions

Use ext property lookup for each version string.

### 4.3 Add two missing dependencies

Add metadata-extractor and xmpcore (both absent from build.gradle).

### 4.4 Discrepancies automatically fixed

| Dependency | Old Gradle | New |
|---|---|---|
| c3p0 | 0.11.2 | 0.12.0 |
| log4j-core | 2.25.3 | 2.25.4 |
| log4j-api | 2.25.3 | 2.25.4 |
| mchange-commons-java | 0.3.2 | 0.4.0 |

---

## Phase 5: Version Sync Verification Script

### 5.1 Create scripts/check-dependency-sync.sh

Bash script (~150-200 lines):
1. Read dependencies.properties into associative array
2. For each key, extract version from Tasks.java, pom.xml, build.gradle
3. Compare all found versions against properties value
4. Report mismatches; exit 0 = sync, 1 = mismatch

---

## Phase 6: GitHub Actions CI Workflow

### 6.1 Create .github/workflows/dependency-sync-check.yml

Triggers on push/PR when build files change.
Single job: checkout, run sync check, report on failure.

```yaml
name: Dependency Version Sync Check
on:
  push:
    paths:
      - dependencies.properties
      - src/main/precompiled/Tasks.java
      - pom.xml
      - build.gradle
      - scripts/check-dependency-sync.sh
  pull_request:
    paths: [same as above]
jobs:
  sync-check:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - run: chmod +x scripts/check-dependency-sync.sh
      - run: ./scripts/check-dependency-sync.sh
```

---

## Phase 7: Documentation Updates

### 7.1 Fix stale versions in AI/KnowledgeBase.md
- Groovy 4.0.26 -> 4.0.28
- C3P0 0.11.2 -> 0.12.0
- Log4j 2.25.3 -> 2.25.4

### 7.2 Add dependency management section to KnowledgeBase.md
### 7.3 Update CONTRIBUTING.md with dependency upgrade workflow
### 7.4 Add inline header comments to all build files

---

## Phase 8: Ant build.xml Bootstrap JAR Centralization

Add property file directive; replace ~30 hardcoded bootstrap JAR paths.

---

## Phase 9: Shell Scripts bld/bld.cmd Bootstrap JAR Centralization

### 9.1 bld (Unix) - grep-based version extraction for bootstrap JARs
### 9.2 bld.cmd (Windows) - for/f and findstr equivalent

---

## Complete File Inventory

### New Files

| File | Purpose |
|---|---|
| dependencies.properties | Single source of truth for all versions |
| scripts/check-dependency-sync.sh | Bash verification script |
| .github/workflows/dependency-sync-check.yml | CI workflow |

### Modified Files

| File | Change Scope | Risk |
|---|---|---|
| src/main/precompiled/Tasks.java | Properties loader + 3 constants + ~20 URLs + unitTests JARs | Medium |
| pom.xml | Plugin + 22 versions + xmpcore + 60 antrun paths | Low |
| build.gradle | Properties loader + 16 versions + 2 new deps | Low |
| build.xml | property file + 30 bootstrap paths | Low |
| bld | grep extraction + BOOTSTRAP_CP variable | Low |
| bld.cmd | for/f extraction + BOOTSTRAP_CP variable | Low |
| AI/KnowledgeBase.md | Stale versions + new section | None |
| CONTRIBUTING.md | New section | None |

### Not Modified

| File | Reason |
|---|---|
| src/main/core/org/kissweb/BuildUtils.java | Framework core |
| .gitignore | Already correct |

---

## Implementation Order

Phase 1 MUST come first. Phases 2-4 in any order. Phase 5 after 2-4. Phase 6 after 5. Phases 7-9 in any order.

---

## Verification Checklist

1. ./scripts/check-dependency-sync.sh exits 0
2. ./bld clean and ./bld build succeeds
3. ./bld libs downloads all JARs correctly
4. ./bld unit-tests produces KissUnitTest.jar correctly
5. mvn validate succeeds (if Maven installed)
6. gradle dependencies resolves (if Gradle installed)
7. CI workflow passes on test PR

---

## Risks and Mitigations

| Risk | Mitigation |
|---|---|
| dependencies.properties not found | RuntimeException with clear path message |
| Static init order breaks | Properties load is first static operation |
| Maven plugin unavailable offline | bld works independently |
| grep fails on Windows | bld.cmd uses native for/f parsing |
| Future hardcoded versions | CI check catches on every push/PR |
