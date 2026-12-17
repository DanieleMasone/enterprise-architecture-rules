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
CONSUMER_SUITES = {
    "example.verify.AnnotatedBoundaryTest", "example.verify.AnnotatedPoliciesTest",
    "example.verify.PackagedBoundaryTest", "example.verify.PackagedPoliciesTest",
}
CANDIDATE_TEST = "resolvesTheStagedJarAndOnlyTheIntendedProductionDependency"
COUNT_KEYS = ("tests", "failures", "errors", "skipped")

# Treat the Maven log as untrusted. Emit known public names and bounded numeric fields only.
MAVEN_VERSION = rb"[0-9]{1,4}(?:\.[0-9]{1,4}){1,3}(?:-(?:(?:M|RC)[0-9]{1,3}|SNAPSHOT))?"
MAVEN_GA = rb"[A-Za-z0-9_.-]{1,80}:[A-Za-z0-9_.-]{1,80}"
MAVEN_FAILURE = re.compile(
    rb"^\[ERROR\] Failed to execute goal(?: (" + MAVEN_GA + rb"):(" + MAVEN_VERSION
    + rb"):([A-Za-z-]{1,25}) \(([A-Za-z0-9_-]{1,48})\))? on project "
    rb"(enterprise-architecture-rules(?:-consumer)?|architecture-tests|catalog):", re.M,
)
MAVEN_COORDINATE = re.compile(
    rb"(?<![\w.:@/\\-])(" + MAVEN_GA + rb"):(?:(?:jar|pom):)?(" + MAVEN_VERSION + rb")(?=$|[\s,;)\]])",
)
PRODUCER_PROJECT = ARTIFACT.encode("ascii")
CONSUMER_EXECUTION = b"verify-packaged-consumer"
EXEC_PLUGIN = b"org.codehaus.mojo:exec-maven-plugin"
PUBLIC_PLUGIN_GOALS = {
    b"org.apache.maven.plugins:maven-clean-plugin": {b"clean"},
    b"org.apache.maven.plugins:maven-compiler-plugin": {b"compile", b"testCompile"},
    b"org.apache.maven.plugins:maven-install-plugin": {b"install-file"},
    b"org.apache.maven.plugins:maven-jar-plugin": {b"jar"},
    b"org.apache.maven.plugins:maven-javadoc-plugin": {b"jar"},
    b"org.apache.maven.plugins:maven-resources-plugin": {b"resources", b"testResources", b"copy-resources"},
    b"org.apache.maven.plugins:maven-source-plugin": {b"jar-no-fork"},
    b"org.apache.maven.plugins:maven-surefire-plugin": {b"test"},
    EXEC_PLUGIN: {b"exec"},
    b"org.jacoco:jacoco-maven-plugin": {b"prepare-agent", b"report"},
}
PUBLIC_DEPENDENCIES = frozenset({
    b"com.tngtech.archunit:archunit", b"com.tngtech.archunit:archunit-junit6",
    b"com.tngtech.archunit:archunit-junit6-api", b"com.tngtech.archunit:archunit-junit6-engine",
    b"com.tngtech.archunit:archunit-junit6-engine-api",
    b"org.apiguardian:apiguardian-api", b"org.opentest4j:opentest4j", b"org.slf4j:slf4j-api",
    b"org.junit.jupiter:junit-jupiter", b"org.junit.jupiter:junit-jupiter-api",
    b"org.junit.jupiter:junit-jupiter-engine", b"org.junit.jupiter:junit-jupiter-params",
    b"org.junit.platform:junit-platform-commons", b"org.junit.platform:junit-platform-engine",
    b"org.junit.platform:junit-platform-launcher",
})


def maven_failure_details(output, resolution):
    lines = [line for line in output.splitlines() if line.startswith((b"[ERROR]", b"Caused by:")) and len(line) <= 8192]
    errors = b"\n".join(lines[-80:])
    failed_goals = MAVEN_FAILURE.findall(errors)
    details = []
    if failed_goals:
        plugin, plugin_version, goal, execution, project = failed_goals[-1]
        consumer_gate = (plugin, goal, execution) == (EXEC_PLUGIN, b"exec", CONSUMER_EXECUTION)
        if consumer_gate:
            # Maven reports the parent exec failure after the child has reported its own failure.
            plugin, plugin_version, goal, execution, project = next(
                (failure for failure in reversed(failed_goals[:-1]) if failure[-1] != PRODUCER_PROJECT),
                failed_goals[-1],
            )
        consumer = project != PRODUCER_PROJECT or consumer_gate
        details.append("Packaged consumer" if consumer else "Producer")
        if consumer_gate and project == PRODUCER_PROJECT:
            # A child plugin may fail to resolve before Maven can name an executing goal.
            details.append("Child goal unavailable")
        elif goal in PUBLIC_PLUGIN_GOALS.get(plugin, ()):
            details.append(f"Failed goal {plugin.decode()}:{plugin_version.decode()}:{goal.decode()}")

    if not resolution:
        return details

    coordinates = dict.fromkeys(
        f"{name.decode()}:{candidate_version.decode()}"
        for name, candidate_version in MAVEN_COORDINATE.findall(errors)
        if name in PUBLIC_DEPENDENCIES or name in PUBLIC_PLUGIN_GOALS
    )
    if coordinates:
        details.append("Public coordinates " + ", ".join(list(coordinates)[:3]))
    statuses = dict.fromkeys(re.findall(
        rb"\b(?:status code\s*[:=]?\s*|HTTP(?:/[\d.]+)?\s+)([45][0-9]{2})\b", errors, re.I))
    details.extend(f"HTTP {status.decode()}" for status in list(statuses)[:2])
    signals = {
        "Plugin resolution failure": rb"PluginResolutionException|Plugin [^\n]+ could not be resolved",
        "Artifact transfer failure": rb"ArtifactTransferException|Could not transfer artifact",
        "Artifact not found": rb"ArtifactNotFoundException|Could not find artifact",
        "DNS lookup failure": rb"UnknownHostException|Could not resolve host|failure in name resolution|Name or service not known",
        "Network timeout": rb"(?:Socket|Connect)TimeoutException|(?:connect|connection|read) timed out",
        "Connection interrupted": rb"Connection refused|Connection reset|No route to host",
        "TLS verification or handshake failure": rb"SSLHandshakeException|PKIX path building failed|certificate verify failed",
        "Cached resolution failure": rb"failure was cached in the local repository|resolution is not reattempted",
        "Maven offline mode": rb"in offline mode",
    }
    details.extend(label for label, pattern in signals.items() if re.search(pattern, output, re.I))
    return details


def report_maven_failure(result, bundle):
    output = re.sub(rb"\x1b\[[0-9;]*m", b"", result.stdout)
    reasons = {
        "Java setup": rb"(?:not defined correctly|does not exist in PATH).*mvnw cannot run",
        "Maven Wrapper download": rb"(?:wget|curl): Failed to fetch|Failed to compile Downloader\.java",
        "Maven Wrapper checksum": rb"Failed to validate Maven distribution SHA-256",
        "artifact checksum": rb"ChecksumFailureException|Checksum validation failed",
        "dependency download or resolution": rb"Could not (?:transfer|resolve|collect dependencies|find artifact)"
                                                rb"|UnknownHostException|Failed to download|Non-resolvable parent POM"
                                                rb"|PluginResolutionException|DependencyResolutionException"
                                                rb"|Plugin [^\n]+ could not be resolved|ArtifactTransferException",
        "compilation": rb"COMPILATION ERROR",
        "test execution": rb"There are test (?:failures|errors)|Tests run: .*?(?:Failures|Errors): [1-9]",
        "Javadoc": rb"Error while generating Javadoc",
        "release compatibility": rb"Failed to execute goal [^\n]+ \(verify-release-compatibility\) on project ",
        "signing": rb"gpg: signing failed|GPG execution failed",
    }
    categories = [key for key, pattern in reasons.items() if re.search(pattern, output)]
    summary = ", ".join(categories) or "unclassified failure"
    step = "release bundle verification" if bundle else "clean verify"
    print(f"Maven {step} failed (exit {result.returncode}, {summary}).", file=sys.stderr)
    if not bundle and "signing" not in categories:
        resolution = "dependency download or resolution" in categories or "Maven Wrapper download" in categories
        for detail in maven_failure_details(output, resolution):
            print(f"  {detail}", file=sys.stderr)
    print("Run the matching Wrapper command in a private terminal for full diagnostics.", file=sys.stderr)


def verified_test_counts():
    verified = {}
    for label, directory in REPORTS:
        counts = dict.fromkeys(COUNT_KEYS, 0)
        executed = set()
        for path in directory.glob("TEST-*.xml"):
            suite = ET.parse(path).getroot()
            if suite.get("name") == "example.verify.PackagedBoundaryTest" and suite.find(
                    f"testcase[@name='{CANDIDATE_TEST}']") is None:
                raise AuditError("The packaged consumer candidate identity test did not run.")
            for key in COUNT_KEYS:
                counts[key] += int(suite.get(key, "0"))
            if int(suite.get("tests", "0")) > int(suite.get("skipped", "0")):
                executed.add(suite.get("name"))
        if not counts["tests"] or any(counts[key] for key in COUNT_KEYS[1:]):
            raise AuditError(f"{label} reports are missing or contain failures, errors, or skips.")
        if label == "Packaged consumer" and not CONSUMER_SUITES <= executed:
            raise AuditError("One or more packaged consumer suites were not discovered.")
        verified[label] = counts["tests"] - counts["skipped"]
    return verified


def verify_reports():
    for label, count in verified_test_counts().items():
        print(f"{label} verified: {count} tests, 0 failures, 0 errors, 0 skipped.")


def verify_maven(bundle, dependency_cache=None):
    command = ["./mvnw", "-B", "-ntp"]
    environment = os.environ.copy()
    if bundle:
        from release import BUNDLE, stable_version

        stable_version(version())
        command += ["-Pcentral-release", "-DskipUpload=true", "clean", "verify"]
    else:
        if dependency_cache:
            command.append(f"-Dconsumer.repository.tail={dependency_cache}")
            # Capture nested resolver causes from both Maven processes. Never forward the trace.
            environment["MAVEN_ARGS"] = (environment.get("MAVEN_ARGS", "") + " -e").strip()
        command += ["clean", "verify"]
    result = subprocess.run(command, cwd=ROOT, env=environment, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, check=False)
    if result.returncode:
        report_maven_failure(result, bundle)
        sys.exit(result.returncode if result.returncode > 0 else 128 - result.returncode)
    verify_reports()
    if bundle and not BUNDLE.is_file():
        sys.exit("The Central plugin did not produce the expected offline bundle.")


def fixture_dependencies(model, dependency_cache, *, runtime=False):
    """Use only the fixture's selected artifacts, never a repository-wide classpath."""
    repository = ROOT / "target/consumer-repository"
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
    if runtime:
        dependencies.update({
            "com/tngtech/archunit/archunit-junit6-engine": archunit,
            "com/tngtech/archunit/archunit-junit6-engine-api": archunit,
            "org/junit/jupiter/junit-jupiter-engine": junit,
            "org/junit/platform/junit-platform-engine": junit,
            "org/junit/platform/junit-platform-launcher": junit,
            "org/slf4j/slf4j-api": "2.0.19",
        })
    jars = {}
    for coordinate, dependency_version in dependencies.items():
        artifact = coordinate.rsplit("/", 1)[-1]
        relative = Path(coordinate) / dependency_version / f"{artifact}-{dependency_version}.jar"
        path = repository / relative
        if dependency_cache and not path.is_file():
            path = dependency_cache / relative
        if not path.is_file():
            raise AuditError(f"Missing packaged consumer dependency {artifact}. Verify with the same cache first.")
        jars[artifact] = path
    return jars


def compile_examples(dependency_cache=None):
    documents = [ROOT / "README.md", *sorted((ROOT / "docs").rglob("*.md"))]
    model = read_pom((ROOT / "pom.xml").read_bytes())
    java_release = pom_value(model, "properties/maven.compiler.release")
    classpath = [ROOT / "target" / f"{ARTIFACT}-{version()}.jar", *fixture_dependencies(model, dependency_cache).values()]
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
    parser.add_argument("--dependency-cache", type=Path, help="Read-only Maven fallback for third-party dependencies")
    args = parser.parse_args()
    task = args.task
    cache = args.dependency_cache
    if cache and (task not in ("verify", "examples") or not cache.is_absolute() or "," in str(cache)):
        parser.error("Use a single absolute dependency cache path with verify or examples.")
    try:
        if task == "examples":
            compile_examples(cache)
        elif task == "reports":
            verify_reports()
        else:
            verify_maven(task == "bundle", cache)
    except AuditError as failure:
        sys.exit(str(failure))
    except (OSError, ET.ParseError):
        sys.exit("Could not read the Maven verification inputs or reports.")
