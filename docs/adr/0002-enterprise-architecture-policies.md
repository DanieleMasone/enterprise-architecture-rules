# Enterprise Java architecture policies

## Context

The [single-rule prototype](0001-required-package-boundaries.md) reproduced the silent destination-selection failure in the React BFF Gateway and ecommerce pilots. A small local helper caught the same issue and retained native dependency behavior. At that scope, the evidence supported keeping the helper local. The maintainer has since approved a broader library under the original Enterprise Architecture Rules identity. The pilots establish a useful behavior and a design constraint for the new library. Adoption was an open question at the time of this decision.

## Decision

Use one producer JAR, Java 21, Apache-2.0, and ArchUnit core as the sole direct production dependency. Use `io.github.danielemasone.archrules` for factories and their configuration. Return native `ArchRule` and allow consumers to compose policies with `CompositeArchRule`. The public factories cover package presence and dependency boundaries, scoped allowlists and domain independence, named layers, explicit module ownership and API access, and package or module cycles.

Consumer configuration supplies ArchUnit package identifiers and local definitions of layers and modules. Immutable configuration can be reused across tests. The importer remains consumer-owned, including choices about generated sources, fixtures, and Maven artifacts.

## Implementation choices

| Concern | Implementation |
| --- | --- |
| Selector validation | Native `PackageMatcher` and explicit required-selector checks over the supplied import |
| Strict empty-import behavior | A native transformer passes one `JavaClasses` scope to a stateless condition, even when the import is empty |
| Dependency evidence | Native `Dependency` edges, including descriptor origins, with dependency objects and source descriptions retained |
| Layer directions | Native `Architectures.layeredArchitecture()`, gated by presence and exclusive ownership |
| Module/API visibility | Validate explicit ownership and permissions per native direct edge so different modules can expose different API package layouts |
| Cycle analysis | Native slice assignment and cycle detection, using a fresh cycle condition for each evaluation |
| Composition | Native rule results and composition, with a private validation adapter for guarded native delegates |

An exact duplicate scope in two named groups is a configuration error. Other overlapping patterns are legitimate when they assign each actual package unambiguously. Invalid imports report missing witnesses or ownership issues before the delegated check. Named module cycles reuse membership and run independently of API visibility and permissions.

The shared support stays package-private. The producer uses no experimental ArchUnit module APIs. Spring-specific needs can use the configured package restrictions or be composed with the consumer's existing checks, including Spring Modulith verification.

## Consequences

The [e-commerce integration](../consumer-examples.md#e-commerce-adoption) later demonstrated how a consumer can add the module policy alongside existing ArchUnit rules.

The reusable library adds consistent scope, presence, and permissions semantics around ArchUnit. A standalone strict endpoint check can still use the local helper. Scope validation detects missing witnesses, while consumers remain responsible for importing complete and correct bytecode. The consumer fixture verifies the JAR across Maven module classpaths. The production-readiness audit preserved the native evaluation result when a strict validation rule delegates to ArchUnit. Regressions cover native reporting at a positive limit and guard against nonpositive or malformed limits that could prevent cycle findings.

Hosted verification passed on Java 21 and 25 with the producer targeting Java 21. Both lanes passed artifact inspection, and the Java 21 output supplied the deployed documentation and quality metrics. Maven Central submission retains its separately reviewed bundle and Portal publication gates. [Hosted verification](https://github.com/DanieleMasone/enterprise-architecture-rules/actions/runs/47150340848) · [Release preparation](../release.md)
