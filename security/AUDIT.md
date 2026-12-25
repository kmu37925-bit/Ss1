# DayFlow — Advanced security verification

This is a risk-based engineering audit and evidence plan for the offline Android task organizer. It is not an OWASP certification or a claim of exhaustive vulnerability coverage.

## Threat assumptions
DayFlow stores task titles, notes, schedules and categories locally. A user can choose a malformed or oversized backup file, another app can attempt inter-process calls, and the Android OS can delay scheduled work. The debug APK and an unlocked, rooted, debuggable or compromised device are not a trusted production environment. No backend, account, remote API, advertising SDK or application Internet permission is intentionally used.

## MASVS control areas
Reference: [OWASP MASVS](https://mas.owasp.org/MASVS/) and [OWASP MASTG](https://mas.owasp.org/MASTG/).

| Area | Implementation / check | Residual limitation |
|---|---|---|
| STORAGE | Room in private app storage with non-destructive v1→v2 schema migration; DataStore; cloud/device backup excluded; bounded and transactional SAF JSON restoration; no broad external storage permissions | Room is not additionally encrypted; exported JSON is readable. Do not store passwords or secrets in tasks. |
| CRYPTO | No app-level secret credentials or custom cryptographic protocol; APK signature and SHA-256 verified in build | Android file encryption depends on device and OS; explicit encrypted backups or app database encryption would be separate product requirements. |
| AUTH | Local application without accounts or authorization server | Unlocked phone users can access tasks. Optional PIN/biometric app lock not implemented. |
| NETWORK | No INTERNET permission; merged APK permissions verified; cleartext disabled | Third-party dependency advisories do not establish reachable network code. Android platform vulnerabilities are outside dependency scan. |
| PLATFORM | Non-exported app receivers; immutable explicit PendingIntents; runtime notification permission; SAF-selected files; bounded reminder requests | Inexact alarms can be delayed by Android. Device test covers manifest and launch, not all vendor-specific behavior. |
| CODE | Versioned Android build; bounded input; parameterized Room; transaction rollback; JVM tests; resolved Maven OSV audit | OSV is a known-advisory check, not detection of unknown vulnerabilities; test/build artifacts and runtime artifacts are distinguished. |
| RESILIENCE | APK signature/hash verified | Debug build intentionally debuggable; no anti-tamper or rooted-device protections. Production release signing and review required. |
| PRIVACY | No analytics or server; user-selected notification title/note with generic lock-screen public version; private storage; backup warnings | Manual JSON files leave the app sandbox; user controls destination. Detailed notifications are visible to notification listeners granted access by Android. |

## Independent findings and remediation
- Bound active reminder work to prevent an imported backup or repeated writes from generating thousands of concurrent alarms/jobs.
- Restore validates all future reminder counts before replacement; expired reminder timestamps in backups are retained but do not generate a notification flood.
- Periodic reconciliation keeps existing unfinished WorkManager scheduling rather than replacing all queued jobs.
- Notification delivery identifies the task and optional custom note, with a private notification and generic public lock-screen version. Notification listeners with OS-granted access can still read detailed notification text.
- Previous build improvements: JSON size and nesting/input validation, cancellation-safe notification claiming, disabled automatic data extraction and no special exact-alarm permission.

## Automated evidence
The **DayFlow advanced security audit** workflow uses independent jobs:
1. Resolve Maven dependencies from the actual Gradle build and query OSV for known advisories; upload the complete inventory and report. Nonzero findings and failed/incomplete scans are reported as failures, rather than waived.
2. Start a disposable Android API 34 emulator and run instrumented security/functional checks. Capture lifecycle and memory samples using adb; these samples are a smoke check rather than a heap leak proof.

Results are versioned per workflow run. The APK build also executes JUnit tests and Android Lint and checks merged permissions, min/target SDK and APK signature. The architecture tests do not imply every security scenario has been tested.

## Android release boundary
The downloadable APK is a debug build. Production release signing, Google Play requirements, independent penetration testing, an encrypted-data threat model, and testing on multiple physical devices are separate release gates. Do not publish or merge without the owner's explicit approval.

The first Android API 34 device run surfaced two failed checks: Compose's
debug PreviewActivity was exported and a UI smoke test could not find its
localized add-task button in the merged semantics tree. The debug manifest
now makes both developer-only activities non-exported, and the UI smoke test
uses stable semantics tags and waits for controls before clicking. The subsequent run 51801837891 passed all seven instrumentation tests, including both repaired checks.
The separate ADB lifecycle sample did not start because the instrumentation runner removed the target
APK after its tests; the workflow now reinstalls the APK explicitly before sampling.
