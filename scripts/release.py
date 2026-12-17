"""Validate release provenance, inspect the exact Central bundle and submit it for review."""

import argparse
import base64
import hashlib
import http.client
import json
import os
import re
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from pathlib import Path, PurePosixPath

from audit import (
    ARTIFACT, GROUP, ROOT, AuditError, archive_files, archive_scan, check_pom,
    disclosure, pom_value, read_pom, require,
)

CENTRAL = "https://central.sonatype.com/api/v1/publisher"
CENTRAL_REPOSITORY = "https://repo.maven.apache.org/maven2"
BUNDLE = ROOT / "target/central-publishing/central-bundle.zip"
BUNDLE_LIMIT = 25_000_000
DIGESTS = ("md5", "sha1", "sha256", "sha512")


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


HTTP = urllib.request.build_opener(NoRedirect())


def stable_version(value):
    require(re.fullmatch(r"(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)", value)
            and len(value) <= 32, "Provide a stable release version in major.minor.patch form.")
    return value


def git(*args):
    result = subprocess.run(["git", *args], cwd=ROOT, capture_output=True, check=False)
    require(result.returncode == 0, "The release tag or its branch history could not be verified.")
    return result.stdout.strip()


def check_tag(release):
    require(os.environ.get("GITHUB_REF") == "refs/heads/main", "Dispatch the release from main.")
    tag = f"refs/tags/v{release}"
    commit = git("rev-parse", "--verify", f"{tag}^{{commit}}").decode()
    dispatch_commit = os.environ.get("GITHUB_SHA", "")
    require(all(re.fullmatch(r"[a-f0-9]{40}", value) for value in (commit, dispatch_commit)),
            "A release and dispatch commit are required.")
    git("merge-base", "--is-ancestor", commit, dispatch_commit)
    pom = git("show", f"{commit}:pom.xml")
    check_pom(pom, release)
    require(pom_value(read_pom(pom), "scm/tag") == f"v{release}", "The tagged POM must name its exact SCM release tag.")
    print(f"Verified v{release} in the dispatched main history.")
    with Path(os.environ["GITHUB_OUTPUT"]).open("a") as out:
        out.write(f"commit={commit}\n")


def check_available(release):
    coordinate = GROUP.replace(".", "/")
    url = f"{CENTRAL_REPOSITORY}/{coordinate}/{ARTIFACT}/{release}/{ARTIFACT}-{release}.pom"
    try:
        with HTTP.open(urllib.request.Request(url, method="HEAD"), timeout=25) as response:
            status = response.status
    except urllib.error.HTTPError as error:
        status = error.code
    except (OSError, urllib.error.URLError):
        raise AuditError("Could not check the release version on Maven Central.") from None
    if status == 404:
        print(f"Maven Central has no POM for {release} (HTTP 404).")
    elif status == 200:
        raise AuditError(f"Version {release} already exists in Maven Central.")
    else:
        raise AuditError(f"Unexpected Maven Central response (HTTP {status}).")


def read_bundle():
    require(BUNDLE.is_file() and not BUNDLE.is_symlink() and BUNDLE.stat().st_size <= BUNDLE_LIMIT,
            "The expected bundle is missing or exceeds the size limit.")
    return BUNDLE.read_bytes()


def checksum(value, algorithm):
    return hashlib.new(algorithm, value, usedforsecurity=algorithm not in {"md5", "sha1"}).hexdigest()


def inspect_bundle(data, release):
    coordinate = f"{GROUP.replace('.', '/')}/{ARTIFACT}/{release}"
    basename = f"{ARTIFACT}-{release}"
    names = {f"{basename}{suffix}" for suffix in (".pom", ".jar", "-sources.jar", "-javadoc.jar")}
    expected = names | {f"{name}.asc" for name in names}
    required = expected | {f"{name}.{digest}" for name in names for digest in DIGESTS}
    allowed = required | {f"{name}.asc.{digest}" for name in names for digest in DIGESTS}
    parents = {p.as_posix() for p in PurePosixPath(f"{coordinate}/{basename}.pom").parents if p.parts}
    entries = archive_files(data, allowed_directories=parents)
    require(all(path.startswith(coordinate + "/") for path in entries), "Bundle contains an unexpected coordinate.")
    payload = {path.removeprefix(coordinate + "/"): value for path, value in entries.items()}
    require(required <= payload.keys() <= allowed, "Unexpected or missing bundle files, signatures, or checksums.")
    for name in payload.keys() - expected:
        original, algorithm = name.rsplit(".", 1)
        require(payload[name].strip().lower() == checksum(payload[original], algorithm).encode(),
                "A bundle checksum failed verification.")
    pom = payload[f"{basename}.pom"]
    check_pom(pom, release)
    require(pom == (ROOT / "pom.xml").read_bytes(), "The bundle POM differs from the verified tagged source.")
    for kind, suffix in (("binary", ""), ("sources", "-sources"), ("javadoc", "-javadoc")):
        filename = f"{basename}{suffix}.jar"
        require(payload[filename] == (ROOT / "target" / filename).read_bytes(),
                f"The bundled {kind} JAR differs from the verified build output.")
        archive_scan(kind, payload[filename], release)
    for name in expected:
        if name.endswith(".asc"):
            require(payload[name].startswith(b"-----BEGIN PGP SIGNATURE-----") and not disclosure(payload[name]),
                    "Unexpected signature format or content.")
    return {name: (payload[name], payload[f"{name}.asc"]) for name in sorted(names)}


def expected_fingerprint():
    value = os.environ.get("GPG_SIGNING_FINGERPRINT", "").upper()
    require(re.fullmatch(r"(?:[A-F0-9]{40}|[A-F0-9]{64})", value), "Configure the full signing-key fingerprint.")
    return value


def gpg(*args, data=None):
    env = os.environ.copy()
    # GnuPG receives the key only on stdin. The Maven signing passphrase belongs to the Maven step.
    env.pop("RELEASE_GPG_PRIVATE_KEY", None)
    return subprocess.run(
        ["gpg", "--no-options", "--batch", *args], input=data, capture_output=True, env=env, check=False,
    )


def import_key():
    fingerprint = expected_fingerprint()
    key = os.environ.get("RELEASE_GPG_PRIVATE_KEY", "")
    keyring = Path(os.environ["GNUPGHOME"])
    require(key, "Configure the release signing key in the protected environment.")
    keyring.mkdir(mode=0o700, parents=True, exist_ok=False)
    result = gpg("--import", data=key.encode())
    require(result.returncode == 0, "Could not import the release signing key.")
    result = gpg("--with-colons", "--fingerprint", "--list-secret-keys")
    require(result.returncode == 0, "Could not confirm the release signing key.")
    primaries = re.findall(rb"^sec:[^\n]*\n(?:grp:[^\n]*\n)?fpr:::::::::([A-F0-9]+):",
                           result.stdout, re.M)
    require(primaries == [fingerprint.encode()], "The imported primary key fingerprint does not match.")
    print("Release signing identity verified.")


def verify_signatures(signed):
    fingerprint = expected_fingerprint().encode()
    with tempfile.TemporaryDirectory(prefix="ear-signatures-", dir=ROOT / "target") as temporary:
        directory = Path(temporary)
        for name, (payload, signature) in signed.items():
            artifact = directory / name
            detached = directory / f"{name}.asc"
            artifact.write_bytes(payload)
            detached.write_bytes(signature)
            result = gpg("--status-fd=1", "--no-auto-key-retrieve", "--verify", str(detached), str(artifact))
            signatures = [line.split()[2:] for line in result.stdout.splitlines()
                          if line.startswith(b"[GNUPG:] VALIDSIG ")]
            require(result.returncode == 0 and len(signatures) == 1
                    and fingerprint in (signatures[0][0], signatures[0][-1]),
                    "A bundle signature failed or was made by an unexpected signing identity.")
            require(not re.search(rb"^\[GNUPG:\] (?:EXPKEYSIG|REVKEYSIG|EXPSIG|BADSIG)\b", result.stdout, re.M),
                    "A bundle signature is expired, revoked or invalid.")


def inspect(release):
    data = read_bundle()
    verify_signatures(inspect_bundle(data, release))
    digest = checksum(data, "sha256")
    print(f"Verified the signed Central bundle for {release}. SHA-256 {digest}")
    if os.environ.get("GITHUB_OUTPUT"):
        with Path(os.environ["GITHUB_OUTPUT"]).open("a") as out:
            out.write(f"sha256={digest}\n")


def request(path, authorization, body=None, content_type=None, expected_status=200):
    headers = {"Authorization": f"Bearer {authorization}"}
    if content_type:
        headers["Content-Type"] = content_type
    try:
        with HTTP.open(urllib.request.Request(CENTRAL + path, data=body, headers=headers, method="POST"),
                       timeout=30) as response:
            require(response.status == expected_status, f"Unexpected Portal response (HTTP {response.status}).")
            data = response.read(64 * 1024 + 1)
            require(len(data) <= 64 * 1024, "Portal response exceeded the size limit. Check the Portal.")
            return data
    except urllib.error.HTTPError as error:
        raise AuditError(f"Central Portal returned HTTP {error.code}.") from None
    except (OSError, http.client.HTTPException):
        raise AuditError("Central Portal request failed. Check the Portal before retrying an upload.") from None


def upload(release):
    data = read_bundle()
    expected = os.environ.get("APPROVED_BUNDLE_SHA256", "")
    require(re.fullmatch(r"[a-f0-9]{64}", expected) and checksum(data, "sha256") == expected,
            "The upload input differs from the inspected bundle.")
    check_available(release)
    username = os.environ.get("CENTRAL_TOKEN_USERNAME", "")
    password = os.environ.get("CENTRAL_TOKEN_PASSWORD", "")
    require(username and password, "Configure the Central Portal user token in the protected environment.")
    authorization = base64.b64encode(f"{username}:{password}".encode()).decode("ascii")
    boundary = uuid.uuid4().hex
    start = (
        f"--{boundary}\r\n"
        'Content-Disposition: form-data; name="bundle"; filename="central-bundle.zip"\r\n'
        "Content-Type: application/octet-stream\r\n\r\n"
    ).encode()
    body = start + data + f"\r\n--{boundary}--\r\n".encode()
    query = urllib.parse.urlencode({"name": f"{ARTIFACT}-{release}", "publishingType": "USER_MANAGED"})
    response = request(f"/upload?{query}", authorization, body, f"multipart/form-data; boundary={boundary}",
                       expected_status=201)
    identifier = response.decode("ascii").strip()
    require(re.fullmatch(r"[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}", identifier),
            "Portal did not return a deployment ID. Check the Portal before retrying.")
    print(f"Central deployment {identifier}: uploaded for manual review.", flush=True)
    for _ in range(30):
        result = json.loads(request(f"/status?id={identifier}", authorization))
        status = result.get("deploymentState") if isinstance(result, dict) else None
        require(isinstance(status, str) and status in {"PENDING", "VALIDATING", "VALIDATED", "FAILED"},
                "Unexpected Central deployment status. Check the Portal.")
        if status in {"VALIDATED", "FAILED"}:
            print(f"Central deployment {identifier}: {status}.")
            require(status == "VALIDATED", "Portal validation failed. Review the deployment in the Portal.")
            return
        time.sleep(8)
    raise AuditError(f"Central deployment {identifier} is still validating. Check the Portal before retrying.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("task", choices=("tag", "available", "import-key", "inspect", "upload"))
    parser.add_argument("version", nargs="?")
    args = parser.parse_args()
    checks = {"tag": check_tag, "available": check_available, "inspect": inspect, "upload": upload}
    try:
        if args.task == "import-key":
            import_key()
        else:
            checks[args.task](stable_version(args.version or ""))
    except AuditError as failure:
        sys.exit(str(failure))
    except (OSError, KeyError, ValueError, UnicodeError):
        sys.exit("A release check could not read or parse its input. Check any recorded Portal deployment before retrying.")


if __name__ == "__main__":
    main()
