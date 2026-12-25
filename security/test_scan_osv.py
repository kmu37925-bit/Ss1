import contextlib
import io
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import Mock
from urllib.error import HTTPError, URLError

import scan_osv


def sample_inventory():
    sources = sorted(scan_osv.REQUIRED)
    return {"schema_version": 1,
            "packages": [{"group": "org.example", "artifact": "lib", "version": "1.2",
                          "sources": sources}],
            "configurations": [{"source": name, "module_count": 1,
                                "non_maven_component_count": 0} for name in sources]}


class AuditTest(unittest.TestCase):
    def setUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.inventory = Path(self.folder.name) / "inventory.json"
        self.report = Path(self.folder.name) / "osv.json"
        self.inventory.write_text(json.dumps(sample_inventory()), encoding="utf-8")

    def scan(self, fake):
        with contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
            code = scan_osv.run_scan(self.inventory, self.report, fake)
        return code, json.loads(self.report.read_text())

    def test_clean(self):
        fake = Mock(return_value={"results": [{}]})
        code, report = self.scan(fake)
        self.assertEqual(code, 0)
        self.assertEqual(report["status"], "clear")
        self.assertEqual(report["packages_scanned"], 1)
        fake.assert_called_once_with("/querybatch", {"queries": [
            {"package": {"ecosystem": "Maven", "name": "org.example:lib"}, "version": "1.2"}]})

    def test_finding_and_detail(self):
        calls = []
        def fake(path, body=None):
            calls.append((path, body))
            if path == "/querybatch":
                return {"results": [{"vulns": [{"id": "GHSA-test-record"}]}]}
            return {"id": "GHSA-test-record", "severity": [
                {"type": "CVSS_V3", "score": "CVSS:3.1/AV:N/AC:L/PR:N/UI:N/S:U/C:H/I:H/A:H"}],
                "database_specific": {"severity": "HIGH"}}
        code, report = self.scan(fake)
        self.assertEqual(code, 1)
        self.assertEqual(report["status"], "findings")
        self.assertEqual(report["findings"][0]["id"], "GHSA-test-record")
        self.assertEqual(report["advisories"]["GHSA-test-record"]["database_specific_severity"], "HIGH")
        self.assertEqual(calls[1][0], "/vulns/GHSA-test-record")

    def test_paginate_and_deduplicate(self):
        def fake(path, body=None):
            if path.startswith("/vulns/"):
                return {"id": path[7:]}
            query = body["queries"][0]
            if query.get("page_token"):
                self.assertEqual(query["page_token"], "next")
                return {"results": [{"vulns": [{"id": "CVE-test"}, {"id": "CVE-next"}]}]}
            return {"results": [{"vulns": [{"id": "CVE-test"}], "next_page_token": "next"}]}
        code, report = self.scan(fake)
        self.assertEqual(code, 1)
        self.assertEqual(len(report["findings"]), 2)
        self.assertEqual(len(report["advisories"]), 2)

    def test_network_error_is_incomplete(self):
        code, report = self.scan(Mock(side_effect=scan_osv.ScanError("Network unavailable")))
        self.assertEqual(code, 2)
        self.assertEqual(report["status"], "incomplete")
        self.assertIn("error", report)

    def test_bad_results_are_incomplete(self):
        for bad in ({"results": []}, {"results": [{"vulns": "unexpected"}]},
                    {"results": [{"vulns": [{"id": "../no"}]}]}, {"results": [None]}):
            with self.subTest(bad=bad):
                code, report = self.scan(Mock(return_value=bad))
                self.assertEqual(code, 2)
                self.assertEqual(report["status"], "incomplete")

    def test_repeated_token(self):
        fake = Mock(return_value={"results": [{"next_page_token": "stuck"}]})
        code, report = self.scan(fake)
        self.assertEqual(code, 2)
        self.assertIn("Repeated", report["error"])

    def test_failed_detail_is_incomplete_but_preserves_matches(self):
        fake = Mock(side_effect=[{"results": [{"vulns": [{"id": "GHSA-test"}]}]},
                                scan_osv.ScanError("detail unavailable")])
        code, report = self.scan(fake)
        self.assertEqual(code, 2)
        self.assertEqual(report["status"], "incomplete")
        self.assertEqual(report["findings"][0]["id"], "GHSA-test")

    def test_empty_or_incomplete_inventory_never_queries(self):
        for invalid in (
            {"schema_version": 1, "packages": [], "configurations": []},
            {**sample_inventory(), "configurations": sample_inventory()["configurations"][:-1]},
        ):
            self.inventory.write_text(json.dumps(invalid))
            fake = Mock()
            code, report = self.scan(fake)
            self.assertEqual(code, 2)
            self.assertEqual(report["status"], "incomplete")
            fake.assert_not_called()

    def test_inconsistent_coverage_counts_fail(self):
        data = sample_inventory()
        data["configurations"][0]["module_count"] = 2
        self.inventory.write_text(json.dumps(data))
        fake = Mock()
        code, report = self.scan(fake)
        self.assertEqual(code, 2)
        self.assertEqual(report["status"], "incomplete")
        fake.assert_not_called()

    def test_retry_then_success(self):
        response = Mock()
        response.read.return_value = b'{"results":[{}]}'
        response.__enter__ = Mock(return_value=response)
        response.__exit__ = Mock(return_value=False)
        opener = Mock()
        opener.open.side_effect = [HTTPError(scan_osv.API, 429, "retry", None, None),
                                   URLError("retry"), response]
        sleep = Mock()
        self.assertEqual(scan_osv.request_json("/querybatch", {"queries": []},
                                               opener=opener, sleep=sleep), {"results": [{}]})
        self.assertEqual(opener.open.call_count, 3)
        self.assertEqual(sleep.call_count, 2)

    def test_http_error_after_retries(self):
        opener = Mock()
        opener.open.side_effect = HTTPError(scan_osv.API, 503, "unavailable", None, None)
        with self.assertRaises(scan_osv.ScanError):
            scan_osv.request_json("/querybatch", {"queries": []}, opener=opener, sleep=Mock())
        self.assertEqual(opener.open.call_count, 3)

    def test_malformed_response_fails(self):
        response = Mock()
        response.read.return_value = b'not-json'
        response.__enter__ = Mock(return_value=response)
        response.__exit__ = Mock(return_value=False)
        opener = Mock()
        opener.open.return_value = response
        with self.assertRaises(scan_osv.ScanError):
            scan_osv.request_json("/querybatch", {"queries": []}, opener=opener, sleep=Mock())

    def test_advisory_detail_once_across_versions(self):
        sources = sorted(scan_osv.REQUIRED)
        one = {"group": "org.example", "artifact": "lib", "version": "1", "sources": sources}
        two = {**one, "version": "2"}
        calls = []
        def fake(path, body=None):
            calls.append(path)
            return {"id": "CVE-example"} if path.startswith("/vulns/") else {"results": [
                {"vulns": [{"id": "CVE-example"}]}, {"vulns": [{"id": "CVE-example"}]}]}
        found = scan_osv.query_maven([one, two], fake)
        details = scan_osv.enrich_findings(found, fake)
        self.assertEqual(len(found), 2)
        self.assertEqual(len(details), 1)
        self.assertEqual(calls, ["/querybatch", "/vulns/CVE-example"])


if __name__ == "__main__":
    unittest.main()
