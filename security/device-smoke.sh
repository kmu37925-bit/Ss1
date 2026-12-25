#!/usr/bin/env bash
# Lifecycle/memory smoke samples only; does not establish absence of memory leaks.
set -euo pipefail
package=com.dayflow.app
activity="$package/.MainActivity"
samples="${1:-6}"
report="${2:-build/reports/security/device}"
[[ "$samples" =~ ^[1-9][0-9]*$ ]] && (( samples <= 30 )) || {
  echo "Usage: $0 [samples 1-30] [report-directory]" >&2
  exit 2
}
mkdir -p "$report"
adb wait-for-device
installed_path="$(adb shell pm path "$package" | tr -d '\r')"
grep -q '^package:' <<< "$installed_path" || {
  echo "Install DayFlow debug APK on a disposable emulator before running." >&2
  exit 1
}
printf 'sample\tpid\ttotal_pss_kib\tactivity_count\n' > "$report/samples.tsv"
for ((i=1; i<=samples; i++)); do
  adb shell input keyevent KEYCODE_HOME
  adb shell am start -W -n "$activity" | tr -d '\r' > "$report/start-$i.txt"
  grep -q '^Status: ok$' "$report/start-$i.txt" || {
    echo "Activity startup failed for iteration $i" >&2
    exit 1
  }
  # Give Android one second to settle before sampling. Do not force GC or kill the process.
  sleep 1
  pid="$(adb shell pidof "$package" | tr -d '\r')"
  [[ -n "$pid" ]] || { echo "App process missing at sample $i" >&2; exit 1; }
  snapshot="$(adb shell dumpsys meminfo "$package" | tr -d '\r')"
  # Report only aggregate counts, not UI, logcat, dumped app storage, or user content.
  pss="$(awk '/TOTAL PSS:/ {for(n=1;n<=NF;n++) if($n=="PSS:"){print $(n+1);exit}}' <<< "$snapshot")"
  activities="$(awk '/Activities:/ {for(n=1;n<=NF;n++) if($n=="Activities:"){print $(n+1);exit}}' <<< "$snapshot")"
  printf '%s\t%s\t%s\t%s\n' "$i" "$pid" "${pss:-unavailable}" "${activities:-unavailable}" >> "$report/samples.tsv"
done
cat "$report/samples.tsv"
echo "Lifecycle smoke completed. Compare PSS and activity counts; samples alone cannot prove absence of leaks."
