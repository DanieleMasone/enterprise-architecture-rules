# Enterprise Architecture Rules

[![CI](https://github.com/DanieleMasone/enterprise-architecture-rules/actions/workflows/ci.yml/badge.svg?branch=main&event=push)](https://github.com/DanieleMasone/enterprise-architecture-rules/actions/workflows/ci.yml)
[![Maven Central](https://img.shields.io/maven-central/v/io.github.danielemasone/enterprise-architecture-rules?label=Maven%20Central)](https://central.sonatype.com/artifact/io.github.danielemasone/enterprise-architecture-rules/1.0.0)
[![Line coverage](https://img.shields.io/endpoint?url=https://danielemasone.github.io/enterprise-architecture-rules/badges/coverage.json)](https://danielemasone.github.io/enterprise-architecture-rules/coverage/)
[![Pages availability](https://img.shields.io/website?url=https://danielemasone.github.io/enterprise-architecture-rules/&up_message=online&down_message=offline&label=pages)](https://danielemasone.github.io/enterprise-architecture-rules/)
[![Apache-2.0 license](https://img.shields.io/github/license/DanieleMasone/enterprise-architecture-rules?label=license)](LICENSE)

Enterprise Architecture Rules provides reusable package policies for Java architecture tests. It checks that selected packages exist in the supplied ArchUnit import and enforces how layers, modules, and domain code depend on one another. It works with layered services, clean and hexagonal architectures, modular monoliths, microservices, and legacy applications with mixed package conventions.

**Stable release** · [1.0.0 on Maven Central](https://central.sonatype.com/artifact/io.github.danielemasone/enterprise-architecture-rules/1.0.0) · Apache-2.0

Development continues on `1.0.1-SNAPSHOT`. CI checks changes against [the verified 1.0.0 release](docs/release.md#100-publication-history). See the [changelog](CHANGELOG.md).

## Live documentation

- [Project overview](https://danielemasone.github.io/enterprise-architecture-rules/)
- [User Guide](https://danielemasone.github.io/enterprise-architecture-rules/user-guide/)
- [Consumer examples](https://danielemasone.github.io/enterprise-architecture-rules/examples/)
- [Javadoc](https://danielemasone.github.io/enterprise-architecture-rules/javadoc/)
- [JaCoCo coverage](https://danielemasone.github.io/enterprise-architecture-rules/coverage/)
- [GitHub Actions](https://github.com/DanieleMasone/enterprise-architecture-rules/actions)
- [Release process](https://danielemasone.github.io/enterprise-architecture-rules/release/)

## Installation

Add this dependency to the Maven module that runs your architecture tests.

```xml
<dependency>
    <groupId>io.github.danielemasone</groupId>
    <artifactId>enterprise-architecture-rules</artifactId>
    <version>1.0.0</version>
    <scope>test</scope>
</dependency>
```

ArchUnit core is transitive. Use the consumer's existing Jupiter setup for ordinary tests. For `@ArchTest`, add the ArchUnit engine for the consumer's JUnit version at test scope. The packaged fixture uses `archunit-junit6`.

## Quick start

This Jupiter test requires both packages and forbids direct dependencies from application code to the HTTP adapter.

```java
import static io.github.danielemasone.archrules.PackageBoundaries.forbidInternalDependencies;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

class ArchitectureTest {

    @Test
    void applicationDoesNotDependOnHttp() {
        var classes = new ClassFileImporter()
                .withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages("com.example.orders");

        forbidInternalDependencies("com.example.orders.application..", "com.example.orders.http..")
                .because("the HTTP adapter calls the application")
                .check(classes);
    }
}
```

## Public API

| Policy | Factory | Typical use |
| --- | --- | --- |
| Required packages | `PackageBoundaries.requirePackages` | Catch a renamed package or incomplete import |
| Forbidden dependency groups | `PackageBoundaries.forbidInternalDependencies` | Prevent BFF service and gateway code from reaching HTTP API code |
| Internal allowlists | `DependencyRules.allowOnlyInternalDependencies` | Limit the BFF API to approved internal destinations |
| Layer directions | `LayerRules.enforce` | Keep inbound adapters, use cases, the model, and outbound adapters directional |
| Module boundaries | `ModuleRules.enforce` | Permit ecommerce ordering to call a catalog API and protect catalog internals |
| Domain independence | `DependencyRules.keepDomainIndependent` | Keep infrastructure and chosen frameworks outside a hexagonal domain |
| Cycles | `CycleRules.noPackageCycles`, `CycleRules.noModuleCycles` | Detect loops between captured package groups or explicitly named modules |

Rules return `ArchRule` and work with `check`, `evaluate`, `as`, `because`, `CompositeArchRule`, and `@ArchTest`. `PackageSelector.required` and `PackageSelector.optional` set presence expectations where a policy accepts typed selectors. See the [User Guide](docs/user-guide.md) for examples and the [compatibility policy](docs/release.md#compatibility-policy) for the supported API and versioning rules.

## Portfolio adoption

Five backend applications use the published 1.0.0 dependency at Maven test scope. Their tests cover module contracts in E-commerce, HTTP API dependencies in React BFF Gateway, layer directions in Order Events Service, internal boundaries alongside Spring Modulith in Order Platform, and package dependencies in Identity Service. See the [consumer integrations and hosted results](docs/consumer-examples.md#published-100-integrations).

## Compatibility and scope

Version `1.0.0` targets Java 21 and uses ArchUnit 1.5.1. [Release commit CI](https://github.com/DanieleMasone/enterprise-architecture-rules/actions/runs/50161815220) passed Maven verification and artifact inspection on Java 21 and 25, then deployed Pages. On JDK 25, the packaged consumer checks application bytecode at release 25 while the library stays at `--release 21`. [CodeQL](https://github.com/DanieleMasone/enterprise-architecture-rules/actions/runs/50161815256) checked Java, Python, and Actions independently.

Presence requires an ordinary class in the explicit import. Package descriptors can still contribute real dependencies. A package selector can match the wrong existing type, and excluded classes remove evidence. These rules analyze static bytecode dependencies. They cannot infer runtime injection, reflective references by name, or message routing. See the [import and matching guidance](docs/user-guide.md#imports-and-package-selectors).

## Local verification

Run the Maven Wrapper on JDK 21.

```sh
./mvnw -B -ntp clean verify
```

The Wrapper pins Maven 3.10.2. The build verifies the assembled JAR through a two-module Maven consumer and creates sources and public Javadoc JARs. JaCoCo reports are written under `target/site/jacoco/`. Use `python3 scripts/build.py verify` with Python 3.9 or later for a redacted Maven summary that also checks producer and packaged-consumer test reports.

Local verification starts with a fresh consumer repository. [Hosted CI](docs/release.md#documentation-and-reporting-build) also lets the consumer read third-party dependencies from the producer's Maven cache. Both paths check the staged POM and JAR against the current build.

For the [compatibility gate](docs/release.md#compatibility-policy), keep the same JDK and run the following command after verification. It uses Python 3.11+ and curl to fetch the pinned baseline and japicmp from Maven Central. CI and release builds require this comparison and a separate run of the consumer tests compiled against the baseline.

```sh
python3 scripts/compatibility.py --baseline 1.0.0
```

After Maven verification, use Python 3.11 or later to run the delivery checks and assemble Pages. The Markdown dependency is isolated in `target/docs-venv`.

```sh
python3 scripts/audit.py source
python3 scripts/audit.py artifacts
python3 -m unittest discover -s scripts -p 'test_*.py'
python3 scripts/build.py examples
python3 -m venv target/docs-venv
target/docs-venv/bin/python -m pip --disable-pip-version-check install --index-url https://pypi.org/simple --require-hashes --only-binary=:all: -r scripts/requirements-docs.txt
target/docs-venv/bin/python scripts/pages.py
python3 scripts/audit.py pages
```

Open `target/pages/index.html` for the local site. See [consumer examples](docs/consumer-examples.md), the [changelog](CHANGELOG.md), and the [security policy](SECURITY.md).

The earlier single-rule experiment reproduced a stale-selector failure, and a [stateless local helper](docs/local-package-presence-guard.md) sufficed for that isolated use case. The [prototype findings](docs/adr/0001-required-package-boundaries.md) and [product scope decision](docs/adr/0002-enterprise-architecture-policies.md) record how that work informed this library.
