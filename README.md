# Enterprise Architecture Rules

Enterprise Architecture Rules provides reusable package policies for Java architecture tests. It checks that selected packages exist in the supplied ArchUnit import and enforces how layers, modules, and domain code depend on one another. It works with layered services, clean and hexagonal architectures, modular monoliths, microservices, and legacy applications with mixed package conventions.

**Development status** · `io.github.danielemasone:enterprise-architecture-rules:0.1.0-SNAPSHOT` · Apache-2.0. The source is public on GitHub. GitHub Pages deployment and the first Maven Central release, `0.1.0`, are pending. [Source repository](https://github.com/DanieleMasone/enterprise-architecture-rules) · [Release preparation](docs/release.md)

## Installation

Add the following dependency to the application or architecture-test module after `0.1.0` is published. This release cannot yet be resolved from Maven Central. For local evaluation, the Wrapper stages the snapshot and verifies it in an isolated Maven consumer.

```xml
<dependency>
    <groupId>io.github.danielemasone</groupId>
    <artifactId>enterprise-architecture-rules</artifactId>
    <version>0.1.0</version>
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

Rules return `ArchRule` and work with `check`, `evaluate`, `as`, `because`, `CompositeArchRule`, and `@ArchTest`. `PackageSelector.required` and `PackageSelector.optional` set presence expectations where a policy accepts typed selectors. Read the [User Guide](docs/user-guide.md) for complete semantics and examples based on BFF, service, and modular architectures.

## Compatibility and scope

The producer targets Java 21 and uses ArchUnit 1.5.1. The initial GitHub Actions run passed Maven verification on Temurin 21.0.13 and 25.0.5. On JDK 25, the packaged consumer compiled its application classes at release 25 while the library stayed at `--release 21`. The subsequent Javadoc audit failed in both jobs. Full hosted delivery verification is pending. [Initial CI run](https://github.com/DanieleMasone/enterprise-architecture-rules/actions/runs/47119865338)

Presence requires an ordinary class in the explicit import. Package descriptors can still contribute real dependencies. A package selector can match the wrong existing type, and excluded classes remove evidence. These rules analyze static bytecode dependencies. They cannot infer runtime injection, reflective references by name, or message routing. See the [import and matching guidance](docs/user-guide.md#imports-and-package-selectors).

## Local verification

Run the Maven Wrapper on JDK 21.

```sh
./mvnw -B -ntp clean verify
```

The Wrapper pins Maven 3.10.2. The build verifies the assembled JAR through a two-module Maven consumer and creates sources and public Javadoc JARs. JaCoCo reports are written under `target/site/jacoco/`. Use `python3 scripts/build.py verify` with Python 3.9 or later for a redacted Maven summary that also checks producer and packaged-consumer test reports.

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
