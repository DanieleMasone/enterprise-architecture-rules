"""Regression tests for the publication gates, using synthetic data and mocked transport."""

import hashlib
import io
import json
import os
import unittest
import urllib.error
import zipfile
from unittest.mock import Mock, patch

import audit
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

    def test_rejects_archive_entries_outside_the_root(self):
        with self.assertRaisesRegex(audit.AuditError, "Unsafe"):
            audit.archive_files(archive({"../outside": b"data"}))

    def test_rejects_extra_empty_directories_in_a_release_archive(self):
        with self.assertRaisesRegex(audit.AuditError, "Unexpected directory"):
            audit.archive_files(archive({"extra/": b""}), allowed_directories={"expected"})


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


if __name__ == "__main__":
    unittest.main()
