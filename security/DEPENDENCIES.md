# Maven dependency vulnerability audit / فحص تبعيات Maven

This audit queries **selected and resolved** external Maven dependency versions (including transitives), not merely versions declared in Gradle. Run it with JDK 17, Gradle 8.13, Android SDK 36 and Python 3.10+ from the repository root:

```sh
./gradlew --no-daemon -I security/dependencies.init.gradle dayflowSecurityInventory
python3 -m unittest discover -s security -p 'test_scan_osv.py' -v
python3 security/scan_osv.py --inventory build/reports/security/maven-inventory.json --report build/reports/security/osv-report.json
```

Files under `build/reports/security/` are generated reports, not committed source. Inspect each advisory's Maven coordinate and source classpath: a build/test dependency is not necessarily packaged in the Android APK. The output separates matched package versions, classpath scope, OSV advisory ID, references, affected ranges, and available CVSS/severity metadata. Verify the listed ranges and applicability before choosing compatible upgrades. A nonzero exit code must not be ignored:

* `0`: all recorded coordinates queried; no matching OSV advisories were returned at that time.
* `1`: one or more package/advisory matches; remediate and re-run the audit.
* `2`: incomplete scan (missing/invalid inventory, unexpected response, network failure, detail/pagination limitation, or inability to write report). It is **not a clean result**.

Coverage includes selected debug/release compile and runtime classpaths; resolvable test, instrumentation, KSP and Kotlin/compiler/annotation-processor classpaths; and the Gradle buildscript classpath where available. A configuration's name/coverage count is included in the inventory. Resolution failures fail the Gradle task, and the scanner checks that required classpaths exist and counts match. Only Maven ecosystem, group/artifact name, version and OSV pagination/record identifiers are sent over HTTPS to `api.osv.dev`; no repository source, task data or credentials are uploaded. Requests retry transient network/HTTP failures; every API pagination token must be followed and each unique matching advisory detail retrieved before declaring a complete scan.

Limitations: excludes Android OS and SDK, Gradle's internal dependencies, arbitrary local files and embedded/native dependency contents not exposed as selected Maven components, and GitHub Actions themselves; optional or unresolvable configurations not enumerated are not guaranteed audited. Dependency databases may be incomplete or outdated; unknown vulnerabilities, code-specific exploitation, dynamic behavior and data protection are not determined by OSV.

Official [OSV batch API](https://google.github.io/osv.dev/post-v1-querybatch/) and [advisory detail API](https://google.github.io/osv.dev/get-v1-vulns/). Results are point-in-time, not a permanent security guarantee.

## DayFlow 1.2 review branch

Commit `c66b7e8` paired Kotlin and the Compose compiler plugin 2.4.21 with
AGP 8.13.2, KSP 2.3.16 and Gradle 8.13. Its OSV scan reported zero matches
among 347 Maven versions, including clearance of the earlier Kotlin plugin finding.
The subsequent Compose BOM change to 2025.08.01 aligns the application and
instrumentation dependencies to address a Compose runtime lint detector crash.
Re-run dependency resolution, OSV and lint on this changed graph before accepting it.

## Historical triage on 2026-12-25

Initial OSV scan matched 64 package/advisory pairs in 333 selected Maven
component versions. These are not 64 unique exploitable application defects:
62 matches were confined to the root Gradle buildscript classpath (3 critical,
25 high, 32 moderate, 2 low), one high match to Guava in KSP build-time
processor classpaths, and one moderate match to JSON-java in JVM unit-test
classpaths. None matched either debug or release application runtime classpaths.

The root buildscript now pins fixed versions for those transitive build
dependencies (Guava 33.7.2-jre, protobuf-java/util 3.25.5, Commons IO 2.22.0,
Commons Compress 1.28.0, jose4j 0.9.6, JDOM 2.0.6.1, Bouncy Castle jdk18on
modules 1.85, and selected Netty 4.1 modules 4.1.142.Final). Related modules
are aligned; these overrides deliberately apply to the buildscript classpath,
not APK runtime dependencies. The app Gradle configuration also pins Guava 33.7.2-jre only in KSP processor classpaths and JSON-java 20260719 only in JVM unit tests. Confirm the selected versions with a new
inventory, run the same OSV scan, and rebuild/test the APK before release.
Official releases/advisories: [Netty](https://netty.io/news/2026/12/07/4-1-142-Final.html),
[Guava](https://github.com/google/guava/releases/tag/v33.7.2),
[Bouncy Castle](https://www.bouncycastle.org/resources/new-release-bouncy-castle-java-1-85/),
[Protobuf](https://github.com/advisories/GHSA-735f-pc8j-v9w8),
[Commons IO](https://commons.apache.org/proper/commons-io/changes.html),
[Commons Compress](https://commons.apache.org/proper/commons-compress/changes.html),
[jose4j](https://bitbucket.org/b_c/jose4j/downloads/?tab=tags), and
[JDOM](https://github.com/hunterhacker/jdom/releases).

**Kotlin advisory at the time:** [CVE-2026-53914 / GHSA-r937-wjx7-w2jp](https://github.com/advisories/GHSA-r937-wjx7-w2jp)
is a moderate, build-tool-only unsafe-deserialization issue in Kotlin Gradle
plugin build-cache metadata with a published fix starting at 2.4.20-Beta1.
Upgrading there is a coordinated change in Kotlin, KSP, Compose compiler, AGP,
and Gradle rather than a safe one-module transitive override of 1.9.24.
As defense in depth, project defaults disable Gradle build/configuration caches,
Kotlin task caching, and Kotlin incremental compilation; CI must avoid
untrusted cache inputs. See [Kotlin cache documentation](https://kotlinlang.org/docs/gradle-compilation-and-caches.html).
These measures do not constitute a patch or prove non-exploitability. The scanner
must continue to report this and any other remaining matches until fixed.

Re-scan of the hardened build on 2026-12-25 (run 51801525449): 331 selected
Maven versions, 1 remaining match (GHSA-r937-wjx7-w2jp, Kotlin Gradle plugin
1.9.24 in the root buildscript only). This verifies removal of 63 initial
package/advisory matches, with none in APK runtime or compile classpaths.
That audit was nonzero for the acknowledged Kotlin advisory; no findings
were hidden or waived.
