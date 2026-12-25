#!/usr/bin/env python3
"""Scan selected, resolved Maven coordinates against OSV. No source or secrets are transmitted."""
from __future__ import annotations

import argparse
from collections import defaultdict
from datetime import datetime, timezone
import json
from pathlib import Path
import re
import sys
import time
from typing import Any, Callable
from urllib.error import HTTPError, URLError
from urllib.parse import quote
from urllib.request import HTTPRedirectHandler, Request, build_opener

API = "https://api.osv.dev/v1"
SOURCE_DOCS = "https://google.github.io/osv.dev/post-v1-querybatch/"
COORDINATE = re.compile(r"[A-Za-z0-9_.-]{1,200}\Z")
VERSION = re.compile(r"[A-Za-z0-9_.+~!\-]{1,200}\Z")
ADVISORY = re.compile(r"[A-Za-z0-9._-]{1,180}\Z")
REQUIRED = {f":app:project:{variant}{usage}Classpath" for variant in ("debug", "release")
            for usage in ("Compile", "Runtime")}
MAX_RESPONSE = 8 * 1024 * 1024
BATCH_SIZE = 80
MAX_PAGES = 80
MAX_DETAILS = 400


class ScanError(Exception):
    """Incomplete or untrustworthy scan; fail closed."""


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise ScanError(f"Unexpected OSV redirect (HTTP {code})")


def request_json(path: str, payload: dict | None = None, *, opener=None,
                 sleep: Callable[[float], None] = time.sleep) -> dict[str, Any]:
    """Send only public Maven coordinates/OSV record identifiers to the fixed API."""
    if not (path == "/querybatch" or
            (path.startswith("/vulns/") and ADVISORY.fullmatch(path[7:]))):
        raise ScanError("Invalid OSV endpoint")
    body = None if payload is None else json.dumps(payload).encode("utf-8")
    req = Request(API + path, data=body, headers={
        "Accept": "application/json", "Content-Type": "application/json",
        "User-Agent": "DayFlow-dependency-security-audit/1"
    })
    opener = opener or build_opener(NoRedirect())
    for attempt in range(3):
        try:
            with opener.open(req, timeout=25) as response:
                raw = response.read(MAX_RESPONSE + 1)
                if len(raw) > MAX_RESPONSE:
                    raise ScanError("OSV response exceeds safe size limit")
                try:
                    parsed = json.loads(raw)
                except (UnicodeDecodeError, json.JSONDecodeError, RecursionError) as exc:
                    raise ScanError("OSV returned malformed JSON") from exc
                if not isinstance(parsed, dict):
                    raise ScanError("OSV response is not an object")
                return parsed
        except HTTPError as exc:
            if exc.code not in (408, 429, 500, 502, 503, 504) or attempt == 2:
                raise ScanError(f"OSV request failed (HTTP {exc.code})") from exc
        except (URLError, TimeoutError, OSError) as exc:
            if attempt == 2:
                raise ScanError("OSV service/network failure after retries") from exc
        sleep(2 ** attempt)
    raise ScanError("OSV request incomplete")


def load_inventory(path: Path) -> tuple[list[dict], list[dict]]:
    try:
        raw = path.read_bytes()
        if len(raw) > 8 * 1024 * 1024:
            raise ScanError("Inventory exceeds maximum supported size")
        obj = json.loads(raw)
    except (OSError, ValueError, RecursionError) as exc:
        raise ScanError("Cannot parse dependency inventory") from exc
    if not isinstance(obj, dict) or obj.get("schema_version") != 1:
        raise ScanError("Invalid dependency inventory schema")
    packages, configs = obj.get("packages"), obj.get("configurations")
    if not isinstance(packages, list) or not packages or len(packages) > 10_000:
        raise ScanError("Dependency inventory missing, empty or too large")
    if not isinstance(configs, list) or not configs:
        raise ScanError("Dependency inventory lacks configuration coverage")
    coverage: dict[str, int] = {}
    for row in configs:
        if not isinstance(row, dict) or not isinstance(row.get("source"), str):
            raise ScanError("Invalid classpath coverage")
        name = row["source"]
        count = row.get("module_count")
        if name in coverage or type(count) is not int or count < 0:
            raise ScanError("Invalid or duplicate classpath coverage")
        if row.get("non_maven_component_count") != 0:
            raise ScanError("Inventory contains a non-Maven component not covered by this audit")
        coverage[name] = count
    if any(coverage.get(name, 0) == 0 for name in REQUIRED):
        raise ScanError("A required Android compile/runtime classpath is missing or empty")
    seen = set()
    counted: dict[str, int] = defaultdict(int)
    for item in packages:
        if not isinstance(item, dict):
            raise ScanError("Invalid dependency")
        group, artifact, version = (item.get(k) for k in ("group", "artifact", "version"))
        if not all(isinstance(x, str) for x in (group, artifact, version)):
            raise ScanError("Invalid dependency coordinates")
        if not COORDINATE.fullmatch(group) or not COORDINATE.fullmatch(artifact) or not VERSION.fullmatch(version):
            raise ScanError("Invalid dependency coordinates")
        key = (group, artifact, version)
        if key in seen:
            raise ScanError("Duplicate dependency coordinate")
        seen.add(key)
        sources = item.get("sources")
        if not isinstance(sources, list) or not sources:
            raise ScanError("Dependency has no classpath source")
        if any(not isinstance(source, str) or source not in coverage for source in sources):
            raise ScanError("Dependency has unknown classpath association")
        if len(set(sources)) != len(sources):
            raise ScanError("Duplicate dependency classpath association")
        for source in sources:
            counted[source] += 1
    if any(counted[k] != count for k, count in coverage.items()):
        raise ScanError("Dependency inventory coverage counts do not agree")
    return packages, configs


def query_maven(packages: list[dict], call: Callable = request_json) -> list[dict]:
    """Keep batch results associated by order and follow every per-query page token."""
    findings = []
    for start in range(0, len(packages), BATCH_SIZE):
        current = [(item, {"package": {"ecosystem": "Maven",
                    "name": f"{item['group']}:{item['artifact']}"},
                    "version": item["version"]}) for item in packages[start:start + BATCH_SIZE]]
        seen_ids, seen_tokens = defaultdict(set), defaultdict(set)
        round_count = 0
        while current:
            round_count += 1
            if round_count > MAX_PAGES:
                raise ScanError("OSV query pagination limit reached")
            response = call("/querybatch", {"queries": [q for _, q in current]})
            results = response.get("results") if isinstance(response, dict) else None
            if not isinstance(results, list) or len(results) != len(current):
                raise ScanError("OSV response count does not match batch")
            more = []
            for (item, q), result in zip(current, results, strict=True):
                if not isinstance(result, dict) or set(result) - {"vulns", "next_page_token"}:
                    raise ScanError("Malformed OSV batch result")
                vulns = result.get("vulns", [])
                if not isinstance(vulns, list):
                    raise ScanError("OSV vulnerability list invalid")
                key = (item["group"], item["artifact"], item["version"])
                for vuln in vulns:
                    vid = vuln.get("id") if isinstance(vuln, dict) else None
                    if not isinstance(vid, str) or not ADVISORY.fullmatch(vid):
                        raise ScanError("OSV advisory ID missing or invalid")
                    if vid not in seen_ids[key]:
                        findings.append({"package": item, "id": vid,
                                         "url": f"https://osv.dev/vulnerability/{quote(vid, safe='')}"})
                        seen_ids[key].add(vid)
                token = result.get("next_page_token", "")
                if not isinstance(token, str) or len(token) > 8192:
                    raise ScanError("OSV page token invalid")
                if token:
                    if token in seen_tokens[key]:
                        raise ScanError("Repeated OSV pagination token")
                    seen_tokens[key].add(token)
                    more.append((item, dict(q, page_token=token)))
            current = more
    return findings


def enrich_findings(findings: list[dict], call: Callable = request_json) -> dict[str, dict]:
    """Fetch each advisory once. Missing detail is an incomplete scan, never a clean pass."""
    ids = sorted({item["id"] for item in findings})
    if len(ids) > MAX_DETAILS:
        raise ScanError("Too many advisories for the bounded detail fetch")
    details = {}
    for vid in ids:
        record = call("/vulns/" + vid)
        if not isinstance(record, dict) or record.get("id") != vid:
            raise ScanError("OSV advisory detail does not match requested ID")
        severity = record.get("severity", [])
        if not isinstance(severity, list):
            raise ScanError("OSV severity field invalid")
        affected = record.get("affected", [])
        if not isinstance(affected, list):
            raise ScanError("OSV affected field invalid")
        # Keep raw CVSS scores/vectors and listed ranges. Do not guess a severity or a safe version.
        details[vid] = {
            "summary": record.get("summary", ""),
            "modified": record.get("modified"),
            "published": record.get("published"),
            "withdrawn": record.get("withdrawn"),
            "aliases": record.get("aliases", []),
            "severity": severity,
            "database_specific_severity": (record.get("database_specific") or {}).get("severity")
                if isinstance(record.get("database_specific") or {}, dict) else None,
            "affected": affected,
            "references": record.get("references", []),
        }
    return details


def run_scan(inventory: Path, report_path: Path, call: Callable = request_json) -> int:
    report = {
        "schema_version": 1, "source": API, "documentation": SOURCE_DOCS,
        "checked_utc": datetime.now(timezone.utc).isoformat(), "status": "incomplete",
        "coverage": [], "packages_scanned": 0, "findings": [], "advisories": {},
        "limitations": [
            "OSV reports known, indexed vulnerabilities; absence of findings is not a security guarantee.",
            "Only selected Maven components recorded by the Gradle configuration inventory are queried.",
            "Android OS/SDK, Gradle internal code, local or embedded native binaries and external actions are outside this Maven scan."
        ],
    }
    code = 2
    try:
        packages, configs = load_inventory(inventory)
        report["coverage"] = configs
        report["findings"] = query_maven(packages, call)
        report["packages_scanned"] = len(packages)
        report["advisories"] = enrich_findings(report["findings"], call)
        report["status"] = "findings" if report["findings"] else "clear"
        code = 1 if report["findings"] else 0
    except (ScanError, OSError, ValueError, TypeError, RecursionError) as exc:
        report["error"] = str(exc)
        print("OSV audit incomplete; inspect JSON report.", file=sys.stderr)
    try:
        report_path.parent.mkdir(parents=True, exist_ok=True)
        report_path.write_text(json.dumps(report, ensure_ascii=False, indent=2, sort_keys=True) + "\n",
                               encoding="utf-8")
    except (OSError, ValueError) as exc:
        print(f"Cannot write OSV report: {type(exc).__name__}", file=sys.stderr)
        return 2
    print(f"OSV audit: {report['status']}; {report['packages_scanned']} Maven versions, "
          f"{len(report['findings'])} package/advisory matches")
    return code


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--inventory", type=Path, required=True)
    parser.add_argument("--report", type=Path, required=True)
    args = parser.parse_args()
    return run_scan(args.inventory, args.report)


if __name__ == "__main__":
    sys.exit(main())
