"""Compare the verified Maven candidate with an explicitly pinned Central release."""

import argparse
import hashlib
import os
import re
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
from pathlib import Path
from zipfile import BadZipFile, ZipFile

from audit import (
    ARTIFACT, GROUP, METADATA, PACKAGE, ROOT, AuditError, archive_scan, check_pom,
    pom_value, read_pom, require, version,
)
from build import CONSUMER_SUITES, REPORTS, fixture_dependencies, verified_test_counts
from release import CENTRAL_REPOSITORY

BASELINES = {"1.0.0": "b08f46eb6b12cd82c601d3b2fbc3d87519ca932bf87b8b8d96c2a1fc60e8cc3f"}
JAPICMP = "0.28.0"
TOOL_SHA256 = "4ec8f0396eaf6669bbbcb0418e17862ef29e81c0f174c5f59ecd11a887988f19"
TARGET = ROOT / "target"
WORK = TARGET / "compatibility"
REPOSITORY = TARGET / "consumer-repository"
COORDINATE = f"{GROUP.replace('.', '/')}/{ARTIFACT}"


def run(command):
    # Keep release credentials out of the tools and never forward raw subprocess diagnostics.
    env = os.environ.copy()
    for key in ("GNUPGHOME", "GPG_SIGNING_FINGERPRINT", "MAVEN_GPG_PASSPHRASE"):
        env.pop(key, None)
    return subprocess.run(command, cwd=ROOT, env=env, capture_output=True, check=False)


def central_jar(relative, digest):
    path = WORK / Path(relative).name
    if path.exists():
        data = path.read_bytes()
    else:
        response = run(["curl", "-q", "--fail", "--silent", "--proto", "=https", "--max-time", "60",
                        "--max-filesize", "25000000", f"{CENTRAL_REPOSITORY}/{relative}"])
        require(response.returncode == 0, f"Could not retrieve {path.name} from Maven Central.")
        data = response.stdout
    require(hashlib.sha256(data).hexdigest() == digest, f"SHA-256 mismatch for {path.name}.")
    if not path.exists():
        path.write_bytes(data)
    return path


def candidate(current):
    name = f"{ARTIFACT}-{current}"
    staged = REPOSITORY / COORDINATE / current / (name + ".jar")
    data = (TARGET / (name + ".jar")).read_bytes()
    require(staged.read_bytes() == data and staged.with_suffix(".pom").read_bytes() == (ROOT / "pom.xml").read_bytes(),
            "Staged artifact differs from the assembled JAR or POM.")
    files = archive_scan("binary", data, current)
    classes = TARGET / "classes"
    require({k: v for k, v in files.items() if k.endswith(".class")} ==
            {p.relative_to(classes).as_posix(): p.read_bytes() for p in classes.rglob("*.class")},
            "Candidate classes differ from the producer output.")
    print(f"Candidate {current} SHA-256 {hashlib.sha256(data).hexdigest()}")
    return staged


def jdk(tool):
    return Path(os.environ["JAVA_HOME"]) / "bin" / tool if os.environ.get("JAVA_HOME") else tool


def compare(tool, old, new, dependencies, report):
    classpath = os.pathsep.join(str(dependencies[key]) for key in ("archunit", "slf4j-api"))
    report.unlink(missing_ok=True)
    result = run([jdk("java"), "-jar", tool, "--old", old, "--new", new, "-a", "public",
                  "--old-classpath", classpath, "--new-classpath", classpath, "--only-modified",
                  "--report-only-filename", "--reproducible-report", "--xml-file", report,
                  "--error-on-source-incompatibility", "--error-on-binary-incompatibility"])
    require(report.is_file(), "japicmp did not produce the API report. Check inputs and dependencies.")
    root = ET.parse(report).getroot()
    require(root.get("oldJar") == old.name and root.get("newJar") == new.name
            and root.get("accessModifier") == "PUBLIC" and root.get("ignoreMissingClasses") == "false"
            and root.find("classes") is not None, "Unexpected japicmp report.")
    changes = root.findall("classes/class")
    print(f"japicmp {JAPICMP} reported {len(changes)} changed public types. See target/compatibility/api.xml.")
    for change in changes:
        name = change.get("fullyQualifiedName", "")
        if re.fullmatch(r"[a-zA-Z0-9_.$]{1,200}", name):
            print(f"  {name}")
    # 0.28.0 can exit zero for a generic-only change marked source-incompatible in XML.
    compatible = all(
        change.get("binaryCompatible") == "true" and change.get("sourceCompatible") == "true"
        for change in changes
    )
    require(result.returncode == 0 and compatible, "Public API compatibility check failed.")


def class_hashes(directory):
    return {path.relative_to(directory): hashlib.sha256(path.read_bytes()).digest()
            for path in directory.rglob("*.class")}


def check_execution(output, count):
    expected = []
    for path in REPORTS[1][1].glob("TEST-*.xml"):
        suite = ET.parse(path).getroot()
        name = suite.get("name")
        require(name in CONSUMER_SUITES, "Unexpected packaged consumer suite.")
        engine = "archunit" if name.startswith("example.verify.Annotated") else "junit-jupiter"
        expected.extend(f"PASS {engine} {name} {case.get('name')}" for case in suite.findall("testcase"))
    executed = [line.removesuffix("()") for line in output.decode().splitlines() if line.startswith("PASS ")]
    require(len(expected) == count >= 11 and sorted(executed) == sorted(expected),
            "Binary consumer execution differs from the verified Jupiter and ArchUnit tests.")


def binary_consumer(old, new, dependencies, cache, count):
    fixture = TARGET / "consumer"
    fixture_version = pom_value(read_pom((fixture / "pom.xml").read_bytes()), "version")
    shared = [fixture / "architecture-tests/target/classes", fixture / f"catalog/target/catalog-{fixture_version}.jar",
              *dependencies.values()]
    # Only the first JAR on each explicit classpath may supply library classes.
    for path in shared:
        if path.is_dir():
            require(not (path / PACKAGE).exists(), "Library classes in fixture output.")
        else:
            with ZipFile(path) as jar:
                require(not any(entry.startswith(PACKAGE + "/") for entry in jar.namelist()),
                        "Unexpected library on the shared consumer classpath.")
    with tempfile.TemporaryDirectory(dir=WORK) as tmp:
        classes = Path(tmp) / "target/test-classes"
        sources = ROOT / "src/it/consumer/architecture-tests/src/test/java"
        compiled = run([jdk("javac"), "-proc:none", "-implicit:none", "-encoding", "UTF-8", "-d", classes,
                        "-cp", os.pathsep.join(map(str, [old, *shared])), ROOT / "scripts/CompatibilityRunner.java",
                        *sorted(sources.rglob("*.java"))])
        before = class_hashes(classes)
        require(compiled.returncode == 0 and before, "Consumer did not compile against the published baseline.")
        model = read_pom((ROOT / "pom.xml").read_bytes())
        archunit = pom_value(model, "properties/archunit.version")
        result = run([jdk("java"), "-cp", os.pathsep.join(map(str, [new, classes, *shared])),
                      f"-Dmaven.repo.local={REPOSITORY}", f"-Dmaven.repo.local.tail={cache or ''}",
                      f"-Dconsumer.library.version={version()}", f"-Dconsumer.archunit.version={archunit}",
                      "CompatibilityRunner", new, *sorted(CONSUMER_SUITES)])
        require(before == class_hashes(classes), "Consumer bytecode changed during execution.")
        if result.returncode and b"java.lang.NoSuchMethodError" in result.stderr:
            raise AuditError("Binary consumer failed to link a method against the candidate.")
        require(result.returncode == 0, "Binary consumer failed. Check linkage, record order and test outcomes.")
        check_execution(result.stdout, count)
        print(f"Binary consumer passed {count} tests with {len(before)} unchanged class files.")


def verify(baseline, cache):
    current = version()
    require(current != baseline, "The release baseline must differ from the candidate.")
    count = verified_test_counts()["Packaged consumer"]
    new = candidate(current)
    model = read_pom((ROOT / "pom.xml").read_bytes())
    dependencies = fixture_dependencies(model, cache, runtime=True)
    WORK.mkdir(exist_ok=True)
    old = central_jar(f"{COORDINATE}/{baseline}/{ARTIFACT}-{baseline}.jar", BASELINES[baseline])
    with ZipFile(old) as jar:
        pom = jar.read(f"{METADATA}/pom.xml")
        check_pom(pom, baseline)
        require(pom_value(read_pom(pom), "properties/archunit.version") == pom_value(model, "properties/archunit.version"),
                "Review the comparison classpaths for this ArchUnit version change.")
    print(f"Baseline {baseline} SHA-256 {BASELINES[baseline]}")
    tool = central_jar(f"com/github/siom79/japicmp/japicmp/{JAPICMP}/japicmp-{JAPICMP}-jar-with-dependencies.jar",
                       TOOL_SHA256)
    compare(tool, old, new, dependencies, WORK / "api.xml")
    binary_consumer(old, new, dependencies, cache, count)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--baseline", choices=BASELINES, required=True)
    parser.add_argument("--dependency-cache", type=Path)
    args = parser.parse_args()
    if args.dependency_cache and (not args.dependency_cache.is_absolute() or "," in str(args.dependency_cache)):
        parser.error("Use a single absolute dependency cache path.")
    try:
        verify(args.baseline, args.dependency_cache)
    except AuditError as error:
        sys.exit(str(error))
    except (OSError, KeyError, ValueError, BadZipFile, ET.ParseError):
        sys.exit("Invalid or missing compatibility inputs. Run clean verification first.")
