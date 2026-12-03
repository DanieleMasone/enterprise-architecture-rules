"""Audit the candidate source tree and the actual publication outputs."""

import argparse
import hashlib
import io
import re
import stat
import struct
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path, PurePosixPath
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parents[1]
GROUP = "io.github.danielemasone"
ARTIFACT = "enterprise-architecture-rules"
PACKAGE = "io/github/danielemasone/archrules"
POM_NS = {"m": "http://maven.apache.org/POM/4.0.0"}
METADATA = f"META-INF/maven/{GROUP}/{ARTIFACT}"
# Configured standard doclet output on JDK 21 and 25. Maven disables bundled fonts on JDK 25.
JAVADOC_FILES = frozenset({
    "element-list", "index.html", "allclasses-index.html", "allpackages-index.html",
    "constant-values.html", "deprecated-list.html", "external-specs.html", "help-doc.html",
    "index-all.html", "new-list.html", "overview-summary.html", "overview-tree.html",
    "preview-list.html", "restricted-list.html", "search-tags.html", "search.html",
    "serialized-form.html", "system-properties.html",
    "member-search-index.js", "module-search-index.js", "package-search-index.js",
    "tag-search-index.js", "type-search-index.js",
    "legal/COPYRIGHT", "legal/LICENSE", "legal/jquery.md", "legal/jqueryUI.md", "legal/dejavufonts.md",
    "legal/ADDITIONAL_LICENSE_INFO", "legal/ASSEMBLY_EXCEPTION",
    "stylesheet.css", "copy.svg", "link.svg", "script.js", "search.js", "search-page.js",
    "resources/glass.png", "resources/x.png", "script-dir/jquery-3.7.1.min.js",
    "script-dir/jquery-ui.min.js", "script-dir/jquery-ui.min.css",
    "resource-files/stylesheet.css", "resource-files/jquery-ui.min.css",
    "resource-files/copy.svg", "resource-files/external-link.svg", "resource-files/link.svg",
    "resource-files/glass.svg", "resource-files/left.svg", "resource-files/right.svg", "resource-files/x.svg",
    "script-files/script.js", "script-files/search.js", "script-files/search-page.js",
    "script-files/jquery-3.7.1.min.js", "script-files/jquery-ui.min.js",
})
JAVADOC_PACKAGE_PAGES = {f"{PACKAGE}/{name}.html" for name in ("package-summary", "package-tree", "package-use")}
PUBLIC_HOSTS = frozenset({
    "github.com", "docs.github.com", "danielemasone.github.io", "api.github.com",
    "img.shields.io",
    "www.apache.org", "apache.org", "maven.apache.org", "repo.maven.apache.org",
    "central.sonatype.org", "central.sonatype.com", "www.archunit.org", "www.slf4j.org",
    "siom79.github.io", "revapi.org", "www.w3.org", "www.eclemma.org", "www.eclipse.org", "www.jacoco.org", "www.oracle.com",
    "docs.oracle.com", "openjdk.org", "jdk.java.net", "oss.oracle.com", "pypi.org",
    "files.pythonhosted.org", "javax.xml.xmlconstants", "www.gnu.org", "gnupg.org",
    "daringfireball.net", "code.google.com", "google.github.io", "github.io",
    "openjsf.org", "js.foundation", "jquery.org", "jqueryui.com", "creativecommons.org",
    "google-code-prettify.googlecode.com", "stackoverflow.com", "stud3.tuwien.ac.at", "www.mozilla.org"
})
PRIVATE_PARTS = frozenset({
    ".git", ".idea", ".vscode", ".settings", ".m2", ".aws", ".secrets",
    ".agents", ".claude", ".codex", "__pycache__", "node_modules", ".venv", ".cache"
})
PRIVATE_NAMES = frozenset({
    "settings.xml", "settings-security.xml", ".netrc", ".npmrc", ".DS_Store", "Thumbs.db",
    "release.properties", "_remote.repositories", "inputFiles.lst", "createdFiles.lst"
})
PRIVATE_SUFFIXES = frozenset({
    ".log", ".iml", ".iws", ".ipr", ".key", ".pem", ".crt", ".cer", ".pfx", ".p12",
    ".jks", ".gpg", ".kdbx", ".tmp", ".swp", ".bak", ".orig", ".pyc", ".lastUpdated"
})
WORKSTATION_PATH = re.compile(
    rb"(?:/(?:Users|home)/|/(?:private/)?var/folders/|/(?:private/)?tmp/)"
    rb"[A-Za-z0-9_.-]+/|[A-Za-z]:[\\/](?:Users|Documents and Settings)[\\/]", re.I
)
CREDENTIAL = re.compile(
    rb"-----BEGIN (?:[A-Z]+ )*PRIVATE KEY(?: BLOCK)?-----"
    rb"|\b(?:gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|(?:AKIA|ASIA)[A-Z0-9]{16})\b"
    rb"|<(?:password|passphrase|privateKey)>[^<\s][^<]*</(?:password|passphrase|privateKey)>",
    re.I,
)
PROXY_SETTING = re.compile(
    rb"(?im)(?:\b(?:https?|all)_proxy|\bD?(?:https?|socks)\.proxy(?:Host|Port))\s*[:=]\s*"
    rb"(?:[a-z0-9][a-z0-9_.:/-]*|['\"][a-z0-9][a-z0-9_.:/-]*)"
)
URL = re.compile(rb"\b(?:https?|ssh|socks5h?)://[A-Za-z0-9_.:@-]+", re.I)
PRIVATE_HOST = re.compile(
    rb"\b(?:[a-z0-9][a-z0-9-]*\.)+(?:internal|corp|intranet|lan|local)\b(?![.-])", re.I
)
# These are source identifiers, not network destinations.
PACKAGE_PREFIXES = (b"example.", b"com.example.", b"io.github.danielemasone.")
LOCAL_MAVEN_PROPERTIES = {b"maven.repo.local", b"dmaven.repo.local"}


class AuditError(ValueError):
    """A redacted, actionable publication check failure."""


def require(condition, message):
    if not condition:
        raise AuditError(message)


def pom_value(model, tag):
    return model.findtext("/".join("m:" + part for part in tag.split("/")), namespaces=POM_NS)


def read_pom(data):
    require(b"<!DOCTYPE" not in data.upper() and b"<!ENTITY" not in data.upper(), "Unexpected POM document type")
    try:
        return ET.fromstring(data)
    except ET.ParseError:
        raise AuditError("Invalid Maven POM") from None


def version():
    return pom_value(read_pom((ROOT / "pom.xml").read_bytes()), "version")


def private_path(path):
    return (
        any(part in PRIVATE_PARTS or part.startswith(".env") for part in path.parts)
        or path.name in PRIVATE_NAMES
        or path.suffix in PRIVATE_SUFFIXES
        or path.name.startswith(("maven-metadata-", "pom.xml.release", "pom.xml.versions"))
    )


def disclosure(data):
    if CREDENTIAL.search(data):
        return "credential or private-key pattern"
    if WORKSTATION_PATH.search(data):
        return "absolute workstation path"
    if PROXY_SETTING.search(data):
        return "proxy configuration"
    for match in URL.finditer(data):
        try:
            address = urlsplit(match.group().decode("ascii"))
            if address.hostname not in PUBLIC_HOSTS or address.username is not None or address.port is not None:
                return "unapproved URL host or embedded credentials"
        except ValueError:
            return "invalid or unapproved URL"
    for match in PRIVATE_HOST.finditer(data):
        host = match.group().lower()
        if host not in LOCAL_MAVEN_PROPERTIES and not host.startswith(PACKAGE_PREFIXES):
            return "private-hostname pattern"
    return None


def check_wrapper():
    data = (ROOT / ".mvn/wrapper/maven-wrapper.properties").read_text()
    properties = dict(line.split("=", 1) for line in data.splitlines()
                      if "=" in line and not line.startswith("#"))
    url = properties.get("distributionUrl", "")
    base = "https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/"
    match = re.fullmatch(re.escape(base) + r"([0-9.]+)/apache-maven-\1-bin\.zip", url)
    require(match and properties.get("distributionType") == "only-script"
            and re.fullmatch(r"[a-f0-9]{64}", properties.get("distributionSha256Sum", "")),
            "Maven Wrapper must use a pinned public distribution and SHA-256.")
    require((ROOT / "mvnw").is_file() and (ROOT / "mvnw").stat().st_mode & stat.S_IXUSR
            and (ROOT / "mvnw.cmd").is_file(), "The project Wrapper launchers are missing or not executable.")


def audit_sources():
    result = subprocess.run(
        ["git", "ls-files", "-z", "--cached", "--others", "--exclude-standard"],
        cwd=ROOT, capture_output=True, check=False,
    )
    require(result.returncode == 0, "Could not enumerate Git-eligible source files")
    candidates = sorted(set(result.stdout.decode().rstrip("\0").split("\0")) - {""})
    require(candidates, "No Git-eligible source files found")
    for number, name in enumerate(candidates, 1):
        path = PurePosixPath(name)
        location = f"source entry {number}"
        require(not private_path(path) and not disclosure(name.encode()), f"{location}: private metadata filename")
        require(path.suffix not in {".class", ".jar", ".zip", ".exec", ".tar", ".gz"},
                f"{location}: generated or unreviewed archive")
        if "target" in path.parts:
            require(re.match(r"^src/(?:it/consumer/[^/]+/src/)?(?:main|test)/java/", name) and path.suffix == ".java",
                    f"{location}: generated build state")
        if path.parts[0] == ".mvn":
            require(name == ".mvn/wrapper/maven-wrapper.properties", f"{location}: unexpected Maven configuration")
        file = ROOT / path
        require(file.is_file() and not file.is_symlink() and file.resolve().is_relative_to(ROOT),
                f"{location}: expected a regular project file")
        data = file.read_bytes()
        reason = disclosure(data)
        require(not reason, f"{location}: {reason}")
        if path.name == "pom.xml":
            model = read_pom(data)
            for tag in ("repositories", "pluginRepositories", "distributionManagement", "servers", "proxies", "mirrors"):
                require(model.find(f".//m:{tag}", POM_NS) is None, f"{location}: unexpected repository or settings metadata")
    check_wrapper()
    print(f"Source disclosure scan passed for {len(candidates)} candidate files. Maven Wrapper configuration verified.")


def archive_files(data, allowed_directories=None):
    try:
        with zipfile.ZipFile(io.BytesIO(data)) as archive:
            files = {}
            seen = set()
            total = 0
            for entry in archive.infolist():
                name = entry.filename
                path = PurePosixPath(name)
                mode = entry.external_attr >> 16
                require(entry.orig_filename == name and name not in seen and not path.is_absolute() and "\\" not in name
                        and not {"..", ".", ""}.intersection(name.rstrip("/").split("/"))
                        and not stat.S_ISLNK(mode) and not (entry.flag_bits & 1),
                        "Unsafe or duplicate archive entry")
                seen.add(name)
                if entry.is_dir():
                    require(allowed_directories is None or path.as_posix() in allowed_directories,
                            "Unexpected directory in release archive")
                    require(not private_path(path) and not disclosure(name.encode()), "Private archive directory name")
                    require(not entry.file_size, "Archive directory carries file data")
                else:
                    total += entry.file_size
                    require(total <= 40_000_000, "Publication archive exceeds the expected size")
                    require(not private_path(path) and not disclosure(name.encode()), "Private archive entry name")
                    files[name] = archive.read(entry)
            return files
    except (zipfile.BadZipFile, NotImplementedError, RuntimeError):
        raise AuditError("Unreadable publication archive") from None


def check_pom(data, expected_version):
    model = read_pom(data)
    require(tuple(pom_value(model, key) for key in ("groupId", "artifactId", "version", "packaging"))
            == (GROUP, ARTIFACT, expected_version, "jar"), "Unexpected publication coordinates")
    for key in ("name", "description", "url", "licenses/license/name", "developers/developer/name",
                "scm/connection", "scm/developerConnection", "scm/url"):
        require(pom_value(model, key), "Required Central POM metadata is missing")
    require(pom_value(model, "properties/maven.compiler.release") == "21", "Unexpected Java target in POM")
    dependencies = model.findall("m:dependencies/m:dependency", POM_NS)
    non_test = [(pom_value(item, "groupId"), pom_value(item, "artifactId"))
                for item in dependencies if pom_value(item, "scope") != "test"]
    require(non_test == [("com.tngtech.archunit", "archunit")], "Unexpected direct production dependency")
    for tag in ("repositories", "pluginRepositories", "distributionManagement", "servers", "proxies", "mirrors"):
        require(model.find(f".//m:{tag}", POM_NS) is None, "Repository or settings metadata in publication POM")
    require(not disclosure(data), "Disclosure finding in publication POM")


def javadoc_page(name, java_sources):
    path = PurePosixPath(name)
    if path.parent.as_posix() not in {PACKAGE, f"{PACKAGE}/class-use"}:
        return False
    owner = path.stem.split(".", 1)[0]
    return (re.fullmatch(r"(?:[A-Za-z_$][\w$]*\.)+html", path.name) is not None
            and f"{PACKAGE}/{owner}.java" in java_sources)


def archive_scan(kind, data, expected_version):
    files = archive_files(data)
    license_path = "META-INF/LICENSE"
    require(files.get(license_path) == (ROOT / "LICENSE").read_bytes(), f"{kind} JAR license is missing or different")
    known_metadata = {license_path, "META-INF/MANIFEST.MF", f"{METADATA}/pom.xml", f"{METADATA}/pom.properties"}
    manifest = files.get("META-INF/MANIFEST.MF", b"").splitlines()
    manifest_fields = {line.partition(b":")[0] for line in manifest if line and not line.startswith(b" ")}
    require(b"Manifest-Version" in manifest_fields and manifest_fields <=
            {b"Manifest-Version", b"Created-By", b"Build-Jdk-Spec", b"Java-Version"},
            f"{kind} JAR manifest contains unexpected metadata")
    if f"{METADATA}/pom.xml" in files:
        require(files[f"{METADATA}/pom.xml"] == (ROOT / "pom.xml").read_bytes(),
                f"{kind} JAR embeds a different POM")
    if f"{METADATA}/pom.properties" in files:
        props = dict(line.decode().split("=", 1) for line in files[f"{METADATA}/pom.properties"].splitlines() if b"=" in line)
        require(props == {"groupId": GROUP, "artifactId": ARTIFACT, "version": expected_version},
                f"{kind} JAR embeds unexpected coordinates")

    payload = set(files) - known_metadata
    source_root = ROOT / "src/main/java"
    java_sources = {path.relative_to(source_root).as_posix(): path for path in source_root.rglob("*.java")}
    if kind == "binary":
        require(f"{METADATA}/pom.xml" in files and f"{METADATA}/pom.properties" in files and payload,
                "Binary JAR is missing Maven metadata or classes")
        for path in payload:
            source = path.split("$", 1)[0].removesuffix(".class") + ".java"
            require(path.endswith(".class") and source in java_sources, "Unintended binary JAR entry")
            require(files[path][:8] == struct.pack(">IHH", 0xCAFEBABE, 0, 65), "Non-Java-21 library class")
    elif kind == "sources":
        require(payload == java_sources.keys() and all(files[name] == java_sources[name].read_bytes() for name in payload),
                "Sources JAR differs from the intended production source set")
    elif kind == "javadoc":
        require({"index.html", "element-list", f"{PACKAGE}/PackageBoundaries.html"} <= payload,
                "Javadoc JAR is missing public API documentation")
        for name in sorted(payload - JAVADOC_FILES - JAVADOC_PACKAGE_PAGES):
            if not javadoc_page(name, java_sources):
                category = "legal notice" if name.startswith("legal/") else "documentation or asset"
                fingerprint = hashlib.sha256(name.encode()).hexdigest()[:16]
                raise AuditError(f"Unexpected payload in Javadoc JAR ({category}, path SHA-256 prefix {fingerprint})")
    else:
        raise AuditError("Unknown archive type")

    for number, (name, body) in enumerate(sorted(files.items()), 1):
        reason = disclosure(body)
        require(not reason, f"{kind} JAR entry {number}: {reason}")
    return files


def audit_artifacts():
    current = version()
    check_pom((ROOT / "pom.xml").read_bytes(), current)
    coordinate = ROOT / "target/consumer-repository" / GROUP.replace(".", "/") / ARTIFACT / current
    basename = f"{ARTIFACT}-{current}"
    require((coordinate / f"{basename}.pom").read_bytes() == (ROOT / "pom.xml").read_bytes()
            and (coordinate / f"{basename}.jar").read_bytes() == (ROOT / "target" / f"{basename}.jar").read_bytes(),
            "The staged consumer coordinates do not match the assembled POM and JAR.")
    for kind, suffix in (("binary", ""), ("sources", "-sources"), ("javadoc", "-javadoc")):
        file = ROOT / "target" / f"{basename}{suffix}.jar"
        files = archive_scan(kind, file.read_bytes(), current)
        print(f"{kind.capitalize()} JAR verified ({len(files)} file entries).")
    for path in (ROOT / "target/consumer").glob("**/pom.xml"):
        require("target" not in path.relative_to(ROOT / "target/consumer").parts and not path.is_symlink(),
                "Unexpected generated consumer POM.")
        data = path.read_bytes()
        require(not disclosure(data) and not re.search(rb"@[A-Za-z0-9_.]+@", data),
                "Disclosure finding or unresolved Maven template placeholder in consumer POM.")
        read_pom(data)


def audit_pages():
    site = ROOT / "target/pages"
    files = [file for file in site.rglob("*") if file.is_file() or file.is_symlink()]
    require(files and (site / "index.html").is_file(), "No assembled Pages site found")
    for number, file in enumerate(sorted(files), 1):
        path = PurePosixPath(file.relative_to(site).as_posix())
        require(not file.is_symlink() and not private_path(path) and file.resolve().is_relative_to(site),
                f"Pages entry {number}: unexpected file")
        reason = disclosure(file.read_bytes())
        require(not reason, f"Pages entry {number}: {reason}")
    print(f"Pages disclosure scan passed for {len(files)} files.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("surface", choices=("source", "artifacts", "pages"))
    args = parser.parse_args()
    checks = {"source": audit_sources, "artifacts": audit_artifacts, "pages": audit_pages}
    try:
        checks[args.surface]()
    except AuditError as failure:
        sys.exit(str(failure))
    except (OSError, UnicodeError, ET.ParseError):
        sys.exit("A publication check could not read or parse its input.")


if __name__ == "__main__":
    main()
