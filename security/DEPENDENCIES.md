# Maven dependency vulnerability audit / فحص تبعيات Maven

This audit queries **selected and resolved** external Maven dependency versions (including transitives), not merely versions declared in Gradle. Run it with JDK 17, Gradle 8.7, Android SDK 34 and Python 3.10+ from the repository root:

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
