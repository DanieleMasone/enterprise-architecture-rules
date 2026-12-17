"""Regression tests for the publication gates, using synthetic data and mocked transport."""

import hashlib
import http.client
import io
import json
import os
import stat
import tempfile
import unittest
import urllib.error
import warnings
import zipfile
from contextlib import redirect_stderr
from pathlib import Path
from unittest.mock import Mock, patch

import audit
import build
import pages
import release


def archive(entries):
    output = io.BytesIO()
    with zipfile.ZipFile(output, "w") as data:
        for name, value in entries.items():
            data.writestr(name, value)
    return output.getvalue()


class DisclosureTest(unittest.TestCase):
    def test_scanner_reports_patterns_without_echoing_content(self):
        for value, category in (
            (b"https://" + b"maven." + b"staging." + b"internal/repository", "unapproved URL host"),
            (b"corp" + b"-mirror.example." + b"internal", "private-hostname"),
            (b"/" + b"Users/" + b"account/project", "absolute workstation path"),
            (b"-Dhttps." + b"proxyHost=mirror." + b"example.com", "proxy configuration"),
            (b"-----BEGIN PGP " + b"PRIVATE KEY BLOCK-----", "credential or private-key"),
        ):
            with self.subTest(category=category):
                self.assertIn(category, audit.disclosure(value))
        self.assertIsNone(audit.disclosure(b"-Dmaven.repo.local=target/consumer-repository"))

    def test_only_allows_the_public_shields_host_and_scans_its_destination(self):
        badge = b"https://img.shields.io/endpoint?url="
        self.assertIsNone(audit.disclosure(badge + b"https://danielemasone.github.io/badges/coverage.json"))
        self.assertIn("unapproved URL host", audit.disclosure(badge + b"https://" + b"synthetic." + b"internal/badge"))
        self.assertIn("unapproved URL host", audit.disclosure(b"https://img.shields.io" + b".example.com/endpoint"))

    def test_rejects_archive_entries_outside_the_root(self):
        with self.assertRaisesRegex(audit.AuditError, "Unsafe"):
            audit.archive_files(archive({"../outside": b"data"}))

    def test_rejects_extra_empty_directories_in_a_release_archive(self):
        with self.assertRaisesRegex(audit.AuditError, "Unexpected directory"):
            audit.archive_files(archive({"extra/": b""}), allowed_directories={"expected"})

    def test_rejects_duplicate_and_symlink_archive_entries(self):
        output = io.BytesIO()
        with zipfile.ZipFile(output, "w") as data, warnings.catch_warnings():
            warnings.simplefilter("ignore", UserWarning)
            data.writestr("file", b"first entry")
            data.writestr("file", b"duplicate entry")
        with self.assertRaisesRegex(audit.AuditError, "Unsafe or duplicate"):
            audit.archive_files(output.getvalue())
        link = zipfile.ZipInfo("link")
        link.create_system = 3
        link.external_attr = (stat.S_IFLNK | 0o777) << 16
        with self.assertRaisesRegex(audit.AuditError, "Unsafe or duplicate"):
            audit.archive_files(archive({link: b"target"}))

    def test_directory_entries_cannot_hide_data_or_private_names(self):
        with self.assertRaisesRegex(audit.AuditError, "directory carries file data"):
            audit.archive_files(archive({"legal/": b"unexpected directory content"}))
        with self.assertRaisesRegex(audit.AuditError, "Private archive directory name"):
            audit.archive_files(archive({"synthetic." + "internal/": b""}))


class JavadocArchiveTest(unittest.TestCase):
    def setUp(self):
        self.payload = {
            "META-INF/MANIFEST.MF": b"Manifest-Version: 1.0\n",
            "META-INF/LICENSE": (audit.ROOT / "LICENSE").read_bytes(),
            "index.html": b"<html></html>",
            "element-list": b"io.github.danielemasone.archrules\n",
            f"{audit.PACKAGE}/PackageBoundaries.html": b"<html></html>",
        }

    def scan(self, extra):
        return audit.archive_scan("javadoc", archive({**self.payload, **extra}), audit.version())

    def test_accepts_the_two_temurin_notices_in_both_runner_layouts(self):
        for resource in ("resources/glass.png", "resource-files/glass.svg"):
            with self.subTest(resource=resource):
                # Synthetic bodies exercise the exact published Temurin entry names.
                notices = {
                    "legal/ADDITIONAL_LICENSE_INFO": b"Additional license information",
                    "legal/ASSEMBLY_EXCEPTION": b"OpenJDK assembly exception",
                    resource: b"Standard Javadoc image",
                }
                self.assertEqual(self.scan(notices).keys(), {**self.payload, **notices}.keys())

    def test_rejects_unexpected_entries_without_printing_the_path(self):
        for name in ("legal/EXTRA_NOTICE", "legal/synthetic.md", "other/ASSEMBLY_EXCEPTION",
                     "resource-files/synthetic.svg", "synthetic.html", "nested/extra.jar"):
            with self.subTest(name=name):
                with self.assertRaises(audit.AuditError) as failure:
                    self.scan({name: b"unexpected payload"})
                message = str(failure.exception)
                self.assertIn("Unexpected payload in Javadoc JAR", message)
                self.assertIn(hashlib.sha256(name.encode()).hexdigest()[:16], message)
                self.assertNotIn(name, message)

    def test_disclosure_scan_still_checks_the_newly_accepted_notices(self):
        synthetic = b"https://" + b"synthetic." + b"internal/service"
        with self.assertRaisesRegex(audit.AuditError, "unapproved URL host") as failure:
            self.scan({"legal/ASSEMBLY_EXCEPTION": synthetic})
        self.assertNotIn(synthetic.decode(), str(failure.exception))


class BuildTest(unittest.TestCase):
    def failure_message(self, output, *, returncode=1, bundle=False):
        summary = io.StringIO()
        with (
            patch.object(build.subprocess, "run", return_value=Mock(returncode=returncode, stdout=output)) as run,
            patch.object(build, "version", return_value="0.1.0"),
            redirect_stderr(summary),
            self.assertRaises(SystemExit) as failure,
        ):
            build.verify_maven(bundle=bundle)
        self.assertEqual(failure.exception.code, returncode)
        run.assert_called_once()
        return summary.getvalue()

    def test_only_unsigned_verification_opts_into_the_consumer_cache(self):
        cache = Path.cwd() / "synthetic cache"
        with (
            patch.dict(os.environ, {"MAVEN_ARGS": "-o"}),
            patch.object(build.subprocess, "run", return_value=Mock(returncode=0)) as run,
            patch.object(build, "verify_reports") as reports,
        ):
            build.verify_maven(False, cache)
            self.assertEqual(run.call_args.args[0], [
                "./mvnw", "-B", "-ntp", f"-Dconsumer.repository.tail={cache}", "clean", "verify",
            ])
            self.assertEqual(run.call_args.kwargs["env"]["MAVEN_ARGS"], "-o -e")
            self.assertEqual(run.call_args.kwargs["stdout"], build.subprocess.PIPE)
            self.assertEqual(run.call_args.kwargs["stderr"], build.subprocess.STDOUT)
            reports.assert_called_once()
            build.verify_maven(False)
            self.assertEqual(run.call_args.args[0], ["./mvnw", "-B", "-ntp", "clean", "verify"])
            self.assertEqual(run.call_args.kwargs["env"]["MAVEN_ARGS"], "-o")

    def test_child_plugin_resolution_without_a_goal_does_not_blame_exec_or_infer_transport(self):
        error = (
            b"[ERROR] Plugin org.apache.maven.plugins:maven-resources-plugin:3.5.0 or one of its dependencies "
            b"could not be resolved:\n"
            b"[ERROR] Failed to execute goal org.codehaus.mojo:exec-maven-plugin:3.8.0:exec "
            b"(verify-packaged-consumer) on project enterprise-architecture-rules: child process failed\n"
        )
        message = self.failure_message(error)
        for field in ("Packaged consumer", "Plugin resolution failure", "maven-resources-plugin:3.5.0"):
            self.assertIn(field, message)
        for absent in ("exec-maven-plugin", "HTTP", "timeout", "transfer failure"):
            self.assertNotIn(absent, message)

    def test_only_reports_recognized_resolver_causes_and_public_coordinates(self):
        error = (
            b"[ERROR] Failed to execute goal on project architecture-tests: Could not resolve dependencies\n"
            b"[ERROR] Could not transfer artifact com.tngtech.archunit:archunit-junit6-engine-api:jar:1.5.1\n"
        )
        for cause, expected in (
            (b"ArtifactTransferException: HTTP/1.1 503", "HTTP 503"),
            (b"ConnectTimeoutException", "Network timeout"),
            (b"ArtifactNotFoundException", "Artifact not found"),
            (b"ChecksumFailureException", "artifact checksum"),
        ):
            with self.subTest(expected=expected):
                message = self.failure_message(error + b"Caused by: " + cause + b": synthetic-private-data")
                self.assertIn(expected, message)
                self.assertIn("com.tngtech.archunit:archunit-junit6-engine-api:1.5.1", message)
                self.assertNotIn("synthetic-private-data", message)

    def test_classifies_wrapper_network_failure_and_preserves_exit_code(self):
        synthetic = b"https://" + b"synthetic." + b"internal/dist.zip"
        message = self.failure_message(b"curl: (6) Could not resolve host\ncurl: Failed to fetch " + synthetic,
                                       returncode=6)
        self.assertIn("Maven Wrapper download", message)
        self.assertIn("DNS lookup failure", message)
        self.assertNotIn(synthetic.decode(), message)

    def test_reports_a_packaged_consumer_resolution_failure_without_parent_exec_noise(self):
        private_url = b"https://" + b"synthetic." + b"internal/repository"
        message = self.failure_message(
            b"\x1b[31m[ERROR]\x1b[m Failed to execute goal on project architecture-tests: "
            b"Could not resolve dependencies for project example:architecture-tests:jar:1.0.0\n"
            b"[ERROR] Could not transfer artifact org.junit.platform:junit-platform-engine:jar:6.1.3 "
            b"from/to synthetic-mirror (" + private_url + b"): status code: 429, reason phrase: synthetic token\n"
            b"[ERROR] Failed to execute goal org.codehaus.mojo:exec-maven-plugin:3.8.0:exec "
            b"(verify-packaged-consumer) on project enterprise-architecture-rules: Process exited with an error"
        )
        for field in ("Packaged consumer", "dependency download or resolution", "HTTP 429",
                      "org.junit.platform:junit-platform-engine:6.1.3"):
            self.assertIn(field, message)
        for private in (private_url.decode(), "synthetic-mirror", "synthetic token", "example:architecture-tests",
                        "Failed goal org.codehaus.mojo:exec-maven-plugin"):
            self.assertNotIn(private, message)

    def test_reports_a_known_failed_producer_goal_and_hides_compiler_source(self):
        private_path = b"/" + b"Users/" + b"sample/project/Example.java"
        message = self.failure_message(
            b"[ERROR] COMPILATION ERROR :\n[ERROR] " + private_path + b":[8,1] synthetic compiler text HTTP 503\n"
            b"[ERROR] Failed to execute goal org.apache.maven.plugins:maven-compiler-plugin:3.16.0:compile "
            b"(default-compile) on project enterprise-architecture-rules: Compilation failure"
        )
        self.assertIn("Producer", message)
        self.assertIn("compilation", message)
        self.assertIn("Failed goal org.apache.maven.plugins:maven-compiler-plugin:3.16.0:compile", message)
        for private in (private_path.decode(), "synthetic compiler text", "HTTP 503"):
            self.assertNotIn(private, message)

    def test_bounds_public_coordinates_and_ignores_unknown_names_and_versions(self):
        message = self.failure_message(
            b"[ERROR] Plugin org.apache.maven.plugins:maven-resources-plugin:3.5.0 or one of its dependencies "
            b"could not be resolved: Could not find artifact com.tngtech.archunit:archunit:jar:1.5.1\n"
            b"[ERROR] Could not find artifact org.junit.jupiter:junit-jupiter:jar:6.1.3\n"
            b"[ERROR] Could not find artifact org.opentest4j:opentest4j:jar:1.3.0\n"
            b"[ERROR] Could not find artifact com.tngtech.archunit:archunit:jar:1.5.2-private-version\n"
            b"[ERROR] Could not find artifact org.junit.jupiter:synthetic-private:jar:1.2.3\n"
            b"[ERROR] Failed to execute goal org.example:synthetic-plugin:3.0.0:private-goal "
            b"(local-lifecycle) on project enterprise-architecture-rules: failed"
        )
        for coordinate in ("org.apache.maven.plugins:maven-resources-plugin:3.5.0",
                           "com.tngtech.archunit:archunit:1.5.1", "org.junit.jupiter:junit-jupiter:6.1.3"):
            self.assertIn(coordinate, message)
        for omitted in ("org.opentest4j:opentest4j", "1.5.2", "synthetic-private", "synthetic-plugin", "private-goal"):
            self.assertNotIn(omitted, message)

    def test_release_failure_keeps_categories_only(self):
        message = self.failure_message(
            b"[ERROR] gpg: signing failed: synthetic signing details\n"
            b"[ERROR] Could not transfer artifact com.tngtech.archunit:archunit:jar:1.5.1: status code: 503\n",
            bundle=True,
        )
        self.assertIn("Maven release bundle verification failed", message)
        self.assertIn("signing", message)
        for omitted in ("synthetic signing details", "com.tngtech.archunit", "HTTP 503"):
            self.assertNotIn(omitted, message)

    def test_uses_separate_verified_test_counts_and_rejects_skips(self):
        with tempfile.TemporaryDirectory() as temporary:
            producer = Path(temporary) / "producer"
            consumer = Path(temporary) / "consumer"
            producer.mkdir()
            consumer.mkdir()
            suite = producer / "TEST-producer.xml"
            suite.write_text('<testsuite name="SyntheticProducer" tests="7"/>')
            boundary = "example.verify.PackagedBoundaryTest"
            for name in build.CONSUMER_SUITES:
                case = build.CANDIDATE_TEST if name == boundary else "syntheticTest"
                (consumer / f"TEST-{name}.xml").write_text(
                    f'<testsuite name="{name}" tests="1"><testcase name="{case}"/></testsuite>')
            with patch.object(build, "REPORTS", (("Producer", producer), ("Packaged consumer", consumer))):
                self.assertEqual(build.verified_test_counts(), {"Producer": 7, "Packaged consumer": 4})
                for key in ("failures", "errors", "skipped"):
                    suite.write_text(f'<testsuite name="SyntheticProducer" tests="7" {key}="1"/>')
                    with self.assertRaisesRegex(audit.AuditError, "reports are missing"):
                        build.verified_test_counts()
                suite.write_text('<testsuite name="SyntheticProducer" tests="7"/>')
                report = consumer / f"TEST-{boundary}.xml"
                report.write_text(f'<testsuite name="{boundary}" tests="1"><testcase name="other"/></testsuite>')
                with self.assertRaisesRegex(audit.AuditError, "identity test"):
                    build.verified_test_counts()
                report.unlink()
                with self.assertRaisesRegex(audit.AuditError, "consumer suites"):
                    build.verified_test_counts()


class PagesTest(unittest.TestCase):
    def test_local_link_path_must_match_the_published_filename_case(self):
        with tempfile.TemporaryDirectory() as temporary, patch.object(pages, "ROUTES", {}):
            site = Path(temporary)
            for name in (".nojekyll", "coverage/index.html", "badges/coverage.json", "badges/branches.json",
                         "assets/site.css", "assets/theme.js", "javadoc/PackageBoundaries.html"):
                path = site / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.touch()
            index = site / "javadoc/index.html"
            guide = site / pages.GUIDE_ALIAS
            guide.parent.mkdir()
            guide.write_text('<!doctype html><html lang="en"><title>User Guide</title>'
                             '<main><h1>User Guide</h1><nav></nav></main></html>')
            with patch.object(pages, "SITE", site), patch("builtins.print"):
                index.write_text('<a href="PackageBoundaries.html">Public API</a>')
                pages.validate()
                index.write_text('<a href="packageBoundaries.html">Public API</a>')
                with self.assertRaisesRegex(audit.AuditError, "Broken local link"):
                    pages.validate()

    def test_both_guide_routes_link_to_the_canonical_guide(self):
        with tempfile.TemporaryDirectory() as temporary, patch.object(pages, "SITE", Path(temporary)):
            body = '<article><h1>User Guide</h1><h2 id="imports-and-package-selectors">Imports</h2></article>'
            for route in (pages.GUIDE, pages.GUIDE_ALIAS):
                pages.page(route, "User Guide", body, "shell doc guide", section="User Guide")
                output = (pages.SITE / route).read_text(encoding="utf-8")
                self.assertIn('<link rel="canonical" href="../user-guide/">', output)
                self.assertIn('<a href="../user-guide/" aria-current="page">User Guide</a>', output)
                self.assertIn(body, output)

    def test_wraps_wide_coverage_tables_in_the_pages_copy(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            report = root / "report"
            resources = report / "jacoco-resources"
            resources.mkdir(parents=True)
            (resources / "report.css").write_text("table { border-collapse: collapse; }")
            native = '<html><head></head><body><table class="coverage"><tr><td>Report</td></tr></table></body></html>'
            (report / "index.html").write_text(native)
            with patch.object(pages, "COVERAGE", report), patch.object(pages, "SITE", root / "pages"):
                pages.copy_coverage()
                output = (pages.SITE / "coverage/index.html").read_text(encoding="utf-8")
                self.assertIn('<meta name="viewport"', output)
                self.assertIn('<div class="coverage-scroll" role="region" aria-label="Coverage table" tabindex="0">', output)
                self.assertIn('<table class="coverage"><tr><td>Report</td></tr></table>', output)
                self.assertEqual((report / "index.html").read_text(), native)


class ReleaseTest(unittest.TestCase):
    def test_only_accepts_stable_exact_versions(self):
        self.assertEqual(release.stable_version("0.1.0"), "0.1.0")
        for value in ("0.1.0-SNAPSHOT", "v0.1.0", "0.1.0-rc.1", "00.1.0", "0.1.0\n"):
            with self.subTest(version=value), self.assertRaises(audit.AuditError):
                release.stable_version(value)

    def test_only_a_definitive_missing_response_allows_submission(self):
        with patch("builtins.print"), patch.object(release.HTTP, "open") as request:
            request.side_effect = urllib.error.HTTPError("", 404, "", None, None)
            release.check_available("0.1.0")
            for status in (301, 401, 403, 429, 500, 503):
                request.side_effect = urllib.error.HTTPError("", status, "", None, None)
                with self.subTest(status=status), self.assertRaisesRegex(audit.AuditError, "Unexpected"):
                    release.check_available("0.1.0")
            request.side_effect = urllib.error.URLError("failure")
            with self.assertRaisesRegex(audit.AuditError, "Could not check"):
                release.check_available("0.1.0")
            request.side_effect = None
            request.return_value.__enter__.return_value.status = 200
            with self.assertRaisesRegex(audit.AuditError, "already exists"):
                release.check_available("0.1.0")

    def test_checksum_mismatch_is_rejected_before_signature_processing(self):
        coordinate = f"{audit.GROUP.replace('.', '/')}/{audit.ARTIFACT}/0.1.0"
        entries = {}
        for suffix in (".pom", ".jar", "-sources.jar", "-javadoc.jar"):
            name = f"{coordinate}/{audit.ARTIFACT}-0.1.0{suffix}"
            entries[name] = b"synthetic release data"
            entries[name + ".asc"] = b"synthetic signature"
            for algorithm in release.DIGESTS:
                entries[f"{name}.{algorithm}"] = release.checksum(entries[name], algorithm).encode()
        entries[f"{coordinate}/{audit.ARTIFACT}-0.1.0.jar.sha256"] = b"0" * 64
        with self.assertRaisesRegex(audit.AuditError, "checksum failed"):
            release.inspect_bundle(archive(entries), "0.1.0")

    def test_accepts_a_known_signing_subkey_and_rejects_another_primary(self):
        primary, subkey = "A" * 40, "B" * 40
        status = f"[GNUPG:] VALIDSIG {subkey} 2026-12-03 0 0 4 0 1 10 00 {{}}\n"
        signed = {"sample.jar": (b"example payload", b"example detached signature")}
        with (patch.dict(os.environ, {"GPG_SIGNING_FINGERPRINT": primary}),
              patch.object(release, "gpg") as verify):
            verify.return_value = Mock(returncode=0, stdout=status.format(primary).encode())
            release.verify_signatures(signed)
            verify.return_value.stdout = status.format("C" * 40).encode()
            with self.assertRaisesRegex(audit.AuditError, "unexpected signing identity"):
                release.verify_signatures(signed)

    def test_never_uploads_bytes_that_differ_from_the_inspected_bundle(self):
        with (patch.object(release, "read_bundle", return_value=b"different bytes"),
              patch.object(release, "request") as request,
              patch.dict(os.environ, {"APPROVED_BUNDLE_SHA256": "0"*64})):
            with self.assertRaisesRegex(audit.AuditError, "differs from the inspected"):
                release.upload("0.1.0")
            request.assert_not_called()

    def test_uses_user_managed_transport_and_only_reads_portal_status(self):
        bundle = b"inspected bundle"
        identifier = "f91122ed-0000-4000-8000-0123456789ab"
        env = {
            "APPROVED_BUNDLE_SHA256": hashlib.sha256(bundle).hexdigest(),
            "CENTRAL_TOKEN_USERNAME": "test-user",
            "CENTRAL_TOKEN_PASSWORD": "test-token",
        }
        with (patch.object(release, "read_bundle", return_value=bundle),
              patch.object(release, "check_available"),
              patch("builtins.print"),
              patch.object(release, "request", side_effect=[
                  identifier.encode(), json.dumps({"deploymentState": "VALIDATED"}).encode(),
              ]) as request,
              patch.dict(os.environ, env)):
            release.upload("0.1.0")
            self.assertEqual(2, request.call_count)
            upload, status = request.call_args_list
            self.assertIn("publishingType=USER_MANAGED", upload.args[0])
            self.assertIn(bundle, upload.args[2])
            self.assertEqual(upload.kwargs["expected_status"], 201)
            self.assertEqual(f"/status?id={identifier}", status.args[0])

    def test_malformed_portal_status_stops_with_a_redacted_error(self):
        bundle = b"inspected bundle"
        identifier = b"f91122ed-0000-4000-8000-0123456789ab"
        env = {
            "APPROVED_BUNDLE_SHA256": hashlib.sha256(bundle).hexdigest(),
            "CENTRAL_TOKEN_USERNAME": "test-user",
            "CENTRAL_TOKEN_PASSWORD": "test-token",
        }
        for malformed in (b"[]", b'{"deploymentState": ["synthetic"]}'):
            with (
                self.subTest(response=malformed),
                patch.object(release, "read_bundle", return_value=bundle),
                patch.object(release, "check_available"),
                patch("builtins.print"),
                patch.object(release, "request", side_effect=[identifier, malformed]) as request,
                patch.dict(os.environ, env),
                self.assertRaisesRegex(audit.AuditError, "Unexpected Central deployment status"),
            ):
                release.upload("0.1.0")
            self.assertEqual(request.call_count, 2)

    def test_incomplete_portal_response_recommends_checking_before_retry(self):
        with patch.object(release.HTTP, "open") as transport:
            transport.return_value.__enter__.return_value.status = 201
            transport.return_value.__enter__.return_value.read.side_effect = http.client.IncompleteRead(b"synthetic")
            with self.assertRaisesRegex(audit.AuditError, "Check the Portal before retrying an upload"):
                release.request("/upload", "test-token", expected_status=201)

    def test_portal_response_must_fit_the_read_limit(self):
        with patch.object(release.HTTP, "open") as transport:
            response = transport.return_value.__enter__.return_value
            response.status = 200
            response.read.return_value = b" " * (64 * 1024 + 1)
            with self.assertRaisesRegex(audit.AuditError, "Portal response exceeded the size limit"):
                release.request("/status", "test-token")


if __name__ == "__main__":
    unittest.main()
