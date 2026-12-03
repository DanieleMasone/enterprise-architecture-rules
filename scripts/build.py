"""Run Maven without forwarding resolver diagnostics and check verified test evidence."""

import argparse
import os
import re
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
from pathlib import Path

from audit import ARTIFACT, ROOT, AuditError, pom_value, read_pom, version

REPORTS = (
    ("Producer", ROOT / "target/surefire-reports"),
    ("Packaged consumer", ROOT / "target/consumer/architecture-tests/target/surefire-reports"),
)
ANNOTATION_SUITES = {"example.verify.AnnotatedBoundaryTest", "example.verify.AnnotatedPoliciesTest"}
COUNT_KEYS = ("tests", "failures", "errors", "skipped")


def verified_test_counts():
    verified = {}
    for label, directory in REPORTS:
        counts = dict.fromkeys(COUNT_KEYS, 0)
        executed = set()
        for path in directory.glob("TEST-*.xml"):
            suite = ET.parse(path).getroot()
            for key in COUNT_KEYS:
                counts[key] += int(suite.get(key, "0"))
            if int(suite.get("tests", "0")) > int(suite.get("skipped", "0")):
                executed.add(suite.get("name"))
        if not counts["tests"] or any(counts[key] for key in COUNT_KEYS[1:]):
            raise AuditError(f"{label} reports are missing or contain failures, errors, or skips.")
        if label == "Packaged consumer" and not ANNOTATION_SUITES <= executed:
            raise AuditError("The packaged ArchUnit annotation suites were not discovered.")
        verified[label] = counts["tests"] - counts["skipped"]
    return verified


def verify_reports():
    for label, count in verified_test_counts().items():
        print(f"{label} verified: {count} tests, 0 failures, 0 errors, 0 skipped.")


def verify_maven(bundle):
    command = ["./mvnw", "-B", "-ntp"]
    if bundle:
        from release import BUNDLE, stable_version

        stable_version(version())
        command += ["-Pcentral-release", "-DskipUpload=true", "clean", "verify"]
    else:
        command += ["clean", "verify"]
    result = subprocess.run(command, cwd=ROOT, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, check=False)
    if result.returncode:
        # Keep raw output in memory. Report only predetermined diagnostic categories.
        output = result.stdout
        reasons = {
            "Java setup": rb"(?:not defined correctly|does not exist in PATH).*mvnw cannot run",
            "Maven Wrapper download": rb"(?:wget|curl): Failed to fetch|Failed to compile Downloader\.java",
            "Maven Wrapper checksum": rb"Failed to validate Maven distribution SHA-256",
            "dependency download or resolution": rb"Could not (?:transfer|resolve|find artifact)|UnknownHostException|Failed to download",
            "compilation": rb"COMPILATION ERROR",
            "test execution": rb"There are test (?:failures|errors)|Tests run: .*Failures: [1-9]",
            "Javadoc": rb"Error while generating Javadoc",
            "signing": rb"gpg: signing failed|GPG execution failed",
        }
        categories = [key for key, pattern in reasons.items() if re.search(pattern, output)]
        summary = ", ".join(categories) or "unclassified failure"
        step = "release bundle verification" if bundle else "clean verify"
        sys.exit(f"Maven {step} failed (exit {result.returncode}, {summary}). "
                 "Run the matching Wrapper command in a private terminal for full diagnostics.")
    verify_reports()
    if bundle and not BUNDLE.is_file():
        sys.exit("The Central plugin did not produce the expected offline bundle.")


def compile_examples():
    documents = [ROOT / "README.md", *sorted((ROOT / "docs").rglob("*.md"))]
    repository = ROOT / "target/consumer-repository"
    classpath = [ROOT / "target" / f"{ARTIFACT}-{version()}.jar"]
    model = read_pom((ROOT / "pom.xml").read_bytes())
    java_release = pom_value(model, "properties/maven.compiler.release")
    archunit = pom_value(model, "properties/archunit.version")
    junit = pom_value(model, "properties/junit-jupiter.version")
    dependencies = {
        "com/tngtech/archunit/archunit": archunit,
        "com/tngtech/archunit/archunit-junit6-api": archunit,
        "org/junit/jupiter/junit-jupiter-api": junit,
        "org/junit/platform/junit-platform-commons": junit,
        "org/apiguardian/apiguardian-api": "1.1.2",
        "org/opentest4j/opentest4j": "1.3.0",
    }
    for coordinate, dependency_version in dependencies.items():
        artifact = coordinate.rsplit("/", 1)[-1]
        classpath.append(repository / coordinate / dependency_version / f"{artifact}-{dependency_version}.jar")
    if not all(path.is_file() for path in classpath):
        sys.exit("Run Maven verification to assemble the library and resolve the packaged-consumer dependencies.")
    java_home = os.environ.get("JAVA_HOME")
    javac = str(Path(java_home) / "bin/javac") if java_home else "javac"
    count = 0
    with tempfile.TemporaryDirectory(prefix="docs-check-", dir=ROOT / "target") as scratch:
        directory = Path(scratch)
        sources = []
        for doc in documents:
            for snippet in re.findall(r"^\x60{3}java\s*\n(.*?)^\x60{3}\s*$", doc.read_text(encoding="utf-8"), re.M | re.S):
                count += 1
                class_name = re.search(r"^\s*(?:(?:public|final) )*class (\w+)", snippet, re.M)
                if class_name:
                    name = class_name.group(1)
                else:
                    name = f"Example{count}"
                    snippet = (
                        "import io.github.danielemasone.archrules.*;\n"
                        "import static io.github.danielemasone.archrules.PackageSelector.*;\n"
                        "import com.tngtech.archunit.lang.CompositeArchRule;\n"
                        "import java.util.List;\n"
                        f"class {name} {{ static void example() {{\n{snippet}\n}} }}\n"
                    )
                source_dir = directory / doc.stem
                source_dir.mkdir(exist_ok=True)
                source = source_dir / f"{name}.java"
                if source.exists():
                    sys.exit("Duplicate top-level documentation example name.")
                source.write_text(snippet, encoding="utf-8")
                sources.append(source)
        if not sources:
            sys.exit("No Java documentation examples were found.")
        result = subprocess.run(
            [javac, "--release", java_release, "-encoding", "UTF-8", "-proc:none", "-Xlint:all", "-Werror",
             "-cp", os.pathsep.join(map(str, classpath)), "-d", str(directory / "classes"), *map(str, sources)],
            capture_output=True, check=False,
        )
        if result.returncode:
            locations = re.findall(rb"[/\\]([A-Za-z0-9_]+\.java):(\d+): (?:error|warning):", result.stderr)
            identifiers = ", ".join(f"{name.decode()}:{line.decode()}" for name, line in locations)
            sys.exit(f"Documentation example compilation failed. {identifiers}")
    print(f"Compiled {count} Java documentation examples with --release {java_release}.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("task", choices=("verify", "bundle", "reports", "examples"))
    task = parser.parse_args().task
    try:
        if task == "examples":
            compile_examples()
        elif task == "reports":
            verify_reports()
        else:
            verify_maven(task == "bundle")
    except AuditError as failure:
        sys.exit(str(failure))
    except (OSError, ET.ParseError):
        sys.exit("Could not read the Maven verification inputs or reports.")
