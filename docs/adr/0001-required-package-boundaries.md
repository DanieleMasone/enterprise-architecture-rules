# Require both packages in a forbidden dependency rule

The prototype decision below is historical. The maintainer later approved the broader [Enterprise Architecture Rules scope](0002-enterprise-architecture-policies.md).

## Context

ArchUnit 1.5.1 raises an assertion for an empty origin selection under its defaults. The destination of `dependOnClassesThat` is a predicate on the dependency, so a stale destination selector can pass silently. A native composition of one dependency rule and two package counts catches the issue on a fresh instance. In the control test, its count condition retains previous matches and accepts a missing target when the same rule is evaluated again.

## Decision

The Java Package Boundaries experiment kept one factory local, returning a standard `ArchRule` in a single Maven JAR. A public ArchUnit transformer presents the supplied `JavaClasses` as one scope. A stateless condition checks both endpoints and emits ordinary violations even for a completely empty import. When both endpoints are present, it reports ArchUnit's direct dependencies and preserves their descriptions and source locations.

## Pilot evidence and publication decision

Phase 3 verified 52 producer and packaged-consumer tests on Java 21. The unmodified BFF and ecommerce architecture suites passed four and eight tests, respectively. Both pilots reproduced the stale-destination failure mode. All three approaches rejected the compiled forbidden references. A small [stateless local guard](../local-package-presence-guard.md) detected missing endpoints on every evaluation, preserved native dependency checks, and required no additional dependency.

The maintainer rejected Maven Central publication of the single-rule artifact. The prototype was unpublished. The pilot evidence supported a local guard where both endpoint packages are required.

## Closeout correction

The pilot found that the prototype discarded `package-info` before collecting dependency origins. Closeout separates endpoint presence from dependency selection. A descriptor cannot establish presence on its own. Its dependencies are evaluated when ordinary imported classes establish both endpoints. The regression test reproduces the original missed annotation edge and compares the corrected finding directly with native ArchUnit.

At prototype closeout, 47 producer tests and six packaged-consumer tests passed on JDK 21. JaCoCo recorded 45 of 45 lines and 20 of 20 branches. Those results describe the original scope.
