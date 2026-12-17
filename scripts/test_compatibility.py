"""Offline regression controls for the compatibility gate."""

import hashlib
import io
import tempfile
import unittest
from contextlib import redirect_stderr
from pathlib import Path
from unittest.mock import Mock, patch

import build
import compatibility as gate
from audit import AuditError


class CompatibilityTest(unittest.TestCase):
    def setUp(self):
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.work = Path(scratch.name)
        self.enterContext(patch.object(gate, "WORK", self.work))

    def test_missing_baseline_does_not_fall_back_to_candidate(self):
        with patch.object(gate, "run", return_value=Mock(returncode=22, stderr=b"private diagnostics")):
            with self.assertRaisesRegex(AuditError, "^Could not retrieve baseline.jar from Maven Central.$"):
                gate.central_jar("baseline.jar", "0" * 64)
        self.assertFalse((self.work / "baseline.jar").exists())

    def test_digest_required_on_download_and_reuse(self):
        digest = hashlib.sha256(b"expected").hexdigest()
        with patch.object(gate, "run", return_value=Mock(returncode=0, stdout=b"wrong")) as download:
            with self.assertRaisesRegex(AuditError, "SHA-256"):
                gate.central_jar("baseline.jar", digest)
            (self.work / "baseline.jar").write_bytes(b"expected")
            gate.central_jar("baseline.jar", digest)
            (self.work / "baseline.jar").write_bytes(b"changed")
            with self.assertRaisesRegex(AuditError, "SHA-256"):
                gate.central_jar("baseline.jar", digest)
            download.assert_called_once()

    def test_comparison_requires_success_and_both_xml_compatibility_flags(self):
        report = self.work / "api.xml"
        dependencies = {"archunit": "archunit.jar", "slf4j-api": "slf4j.jar"}

        def compare():
            gate.compare("tool.jar", Path("old.jar"), Path("new.jar"), dependencies, report)

        def tool(command):
            self.assertFalse(report.exists())
            report.write_text(
                '<japicmp oldJar="old.jar" newJar="new.jar" accessModifier="PUBLIC" ignoreMissingClasses="false">'
                f'<classes><class changeStatus="UNCHANGED" binaryCompatible="{binary}" sourceCompatible="{source}"/>'
                '</classes></japicmp>')
            return Mock(returncode=status)

        with patch.object(gate, "run", side_effect=tool), patch("builtins.print"):
            status, binary, source = 0, "true", "true"
            compare()
            for status, binary, source in ((0, "true", "false"), (0, "false", "true"), (1, "true", "true")):
                with self.subTest(status=status, binary=binary, source=source), self.assertRaises(AuditError):
                    compare()
        with patch.object(gate, "run", return_value=Mock(returncode=0)):
            with self.assertRaisesRegex(AuditError, "did not produce"):
                compare()

    def test_rejects_missing_or_substituted_binary_tests_and_engines(self):
        cases = "".join(f'<testcase name="rule{i}"/>' for i in range(11))
        (self.work / "TEST-example.xml").write_text(
            f'<testsuite name="example.verify.AnnotatedPoliciesTest">{cases}</testsuite>')
        passed = [f"PASS archunit example.verify.AnnotatedPoliciesTest rule{i}" for i in range(11)]
        with patch.object(gate, "REPORTS", (None, ("consumer", self.work))):
            gate.check_execution("\n".join(passed).encode(), 11)
            for records in ([], passed[1:], passed[1:] + [passed[1]],
                            [line.replace("archunit", "junit-jupiter") for line in passed]):
                with self.assertRaises(AuditError):
                    gate.check_execution("\n".join(records).encode(), 11)

    def test_release_checks_the_reviewed_baseline_before_signing(self):
        pom = gate.read_pom((gate.ROOT / "pom.xml").read_bytes())
        profile = pom.find(".//{*}profile[{*}id='central-release']")
        phases = {item.findtext("{*}id"): item.findtext("{*}phase") for item in profile.findall(".//{*}execution")}
        self.assertEqual(phases["verify-release-compatibility"], "post-integration-test")
        self.assertEqual(phases["sign-release-artifacts"], "verify")
        self.assertEqual(phases["assemble-inspectable-central-bundle"], "verify")
        execution = profile.find(".//{*}execution[{*}id='verify-release-compatibility']")
        arguments = [node.text for node in execution.findall(".//{*}argument")]
        self.assertEqual(arguments, ["scripts/compatibility.py", "--baseline", "1.0.0"])
        self.assertEqual(set(gate.BASELINES), {arguments[-1]})

    def test_release_failure_exposes_only_the_category(self):
        output = (b"[ERROR] Failed to execute goal org.codehaus.mojo:exec-maven-plugin:3.8.0:exec "
                  b"(verify-release-compatibility) on project enterprise-architecture-rules: private detail")
        with redirect_stderr(io.StringIO()) as summary:
            build.report_maven_failure(Mock(returncode=1, stdout=output), bundle=True)
        self.assertIn("release compatibility", summary.getvalue())
        self.assertNotIn("private detail", summary.getvalue())
