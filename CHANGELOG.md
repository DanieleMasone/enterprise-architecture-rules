# Changelog

## Unreleased

- Document the five [merged consumer integrations](docs/consumer-examples.md#published-100-integrations), their architecture policies and hosted verification.

<a id="100-prepared-unpublished"></a>

## 1.0.0 (2026-12-17)

[Maven Central](https://central.sonatype.com/artifact/io.github.danielemasone/enterprise-architecture-rules/1.0.0) published 1.0.0 on December 17, 2026 UTC. [Independent verification](docs/release.md#100-publication-history) confirmed that the production sources and public API match [0.1.0](#010-2026-12-03). The changes concern compatibility, testing and delivery.

- Document the [merged e-commerce adoption](docs/consumer-examples.md#e-commerce-adoption) of 0.1.0 alongside eight native ArchUnit rules.
- Add regression coverage for broad allowlist selectors, module API visibility in partial imports and non-transitive module permissions.
- Define the [public compatibility policy](docs/release.md#compatibility-policy), including argument roles and diagnostic guarantees.
- Compare public source and binary compatibility with 0.1.0 and run consumer tests compiled against that release on 1.0.0 in CI and before signing.
- Reuse third-party Maven dependencies in hosted CI, verify the exact staged POM and JAR, and distinguish child resolution failures in sanitized build summaries.

<a id="010-prepared-2026-12-03"></a>

## 0.1.0 (2026-12-03)

First stable release, published on [Maven Central](https://central.sonatype.com/artifact/io.github.danielemasone/enterprise-architecture-rules/0.1.0). The date follows Central's publication metadata in UTC.

- Provide strict package presence, forbidden package dependencies, scoped allowlists, and domain independence for ArchUnit tests.
- Add named layer directions, module API visibility and permissions, and native cycle checks for package groups and modules.
- Preserve native dependency evidence, including dependencies from package annotations. Preserve the native report when cycle detection reaches its configured limit and reject limits that could suppress all cycle findings.
- Verify the assembled JAR through a two-module Maven consumer. Generate public Javadoc, sources and Javadoc JARs, and JaCoCo reports.
- Prepare the documentation site, Java 21 and 25 CI, Java, Actions, and Python CodeQL analysis, and a reviewed Maven Central submission workflow.
- Recognize the standard Temurin assembly exception and additional license information in the Javadoc archive audit. Validate generated resource paths and report rejected paths by fingerprint.
- Check Pages paths with exact filename casing. Report sanitized Maven goals, public coordinates, and network failures, and handle ambiguous Central Portal responses without resubmitting.
- Link to live project documentation and verification from the README, with live CI, line coverage, Pages, and license badges.
- Add a guided architecture and testing overview to Pages. Render the canonical User Guide at `/user-guide/` and preserve `/guide/` and its section links.
- Read site quality metrics from JaCoCo and verified Java test reports. Make tables in the published JaCoCo report scroll within narrow screens.
