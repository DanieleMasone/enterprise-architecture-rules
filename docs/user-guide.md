# Enterprise Architecture Rules User Guide

Use Enterprise Architecture Rules to check which Java packages must exist and how they may depend on one another. Start with one boundary, then add layer, module, domain, or cycle checks as your architecture grows.

## Prerequisites

- Use Java 21 or later with the project's Maven Wrapper for local evaluation. Hosted CI verifies Java 21 and 25.
- Put the library and the relevant application artifacts on the architecture-test classpath. Use ArchUnit core for explicit imports or add the test engine that matches your JUnit version for `@ArchTest` discovery.
- Run architecture checks after compiling the application classes. For a multi-module project, import the relevant production packages from the test module that can reach them all.

## Installation

Add [Enterprise Architecture Rules 1.0.0](https://central.sonatype.com/artifact/io.github.danielemasone/enterprise-architecture-rules/1.0.0) from Maven Central to the module that runs your architecture tests.

```xml
<dependency>
    <groupId>io.github.danielemasone</groupId>
    <artifactId>enterprise-architecture-rules</artifactId>
    <version>1.0.0</version>
    <scope>test</scope>
</dependency>
```

Maven brings in ArchUnit core 1.5.1 transitively. Use your existing Jupiter setup for ordinary tests. For `@ArchTest`, also add the matching ArchUnit JUnit engine at test scope.

To verify a source checkout, run `./mvnw -B -ntp clean verify` in this repository. The [packaged consumer](consumer-examples.md) uses the locally built POM and JAR in `target/consumer-repository`.

## Getting started

1. Select the origin and destination packages of one boundary, such as a service package and an HTTP adapter. Decide whether each selector should include subpackages.
2. Import both packages, assert that the expected application classes are present, and run the [Jupiter quick start](../README.md#quick-start). Check a known allowed case and a known forbidden dependency before expanding the policy.
3. Keep the application’s existing tests and compose additional rules as needed. For annotation-based discovery, use the [complete `@ArchTest` example](#running-and-composing-rules).

## Imports and package selectors

`ClassFileImporter` and `@AnalyzeClasses` determine the evidence. For an application split across Maven modules, put the participating modules on the architecture-test classpath and import their production packages together. Tests, generated classes, jars, and locations follow the consumer's import options. Add real exclusions in the importer so tests reflect the set you intend to govern. Assert known classes in important test scopes, particularly when adding an import option.

An exact pattern such as `com.example.shop.api` selects just that package. `com.example.shop.api..` includes descendants. `*` matches within a single segment, `[api|web]` matches either alternative, and matching is case-sensitive. A selector with alternatives requires one match, which differs from requiring each alternative as its own selector. [ArchUnit package identifiers](https://www.archunit.org/userguide/html/000_Index.html#_package_identifiers)

A required selector needs an explicitly imported class other than `package-info` or `module-info`. Optional selectors still apply to matching packages and dependencies. Required selectors can share a witness unless the policy requires exclusive layer or module ownership. One match establishes presence only. Other classes may be missing, and a valid selector can match the wrong package.

## Running and composing rules

### Jupiter and native composition

Use `rule.check(classes)` in a Jupiter test with a `ClassFileImporter`, as shown in the [quick start](../README.md#quick-start). Use `rule.evaluate(classes)` to inspect `hasViolation()` or `getFailureReport()`. Add a description with `as` and an architectural reason with `because`. Use `CompositeArchRule` to keep separate concerns under one entry point. Independent constituent rules are evaluated even if another constituent reports a violation.

### Annotation-based discovery

For annotation-based discovery, add the consumer's matching ArchUnit JUnit engine. This complete test works with the JUnit 6 engine used by the packaged fixture.

```java
import static io.github.danielemasone.archrules.PackageBoundaries.forbidInternalDependencies;
import static io.github.danielemasone.archrules.PackageBoundaries.requirePackages;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.CompositeArchRule;

@AnalyzeClasses(packages = "example.shop", importOptions = ImportOption.DoNotIncludeTests.class)
class ShopArchitectureTest {

    @ArchTest
    static final ArchRule packageBoundaries = CompositeArchRule
            .of(requirePackages("example.shop.ordering..", "example.shop.catalog.."))
            .and(forbidInternalDependencies("example.shop.ordering..", "example.shop.catalog.internal.."))
            .as("protect catalog internals")
            .because("ordering uses the catalog's public API");
}
```

The documented configuration objects and collections are immutable. Repeated or concurrent evaluations use each supplied import independently. Treat the import and ArchUnit configuration as read-only during checks. The cycle policy creates a fresh native condition for each evaluation. Native ArchUnit filtering and cycle-reporting settings still apply. The library never changes global ArchUnit settings. `allowEmptyShould(true)` cannot make a missing required package pass.

The snippets below use `var` in a test method or policy factory. Where needed, import the policy classes from `io.github.danielemasone.archrules`, `java.util.List`, and the static factories `PackageSelector.required` and `PackageSelector.optional`.

## Required packages and forbidden dependencies

`PackageBoundaries.requirePackages` checks every listed selector. The two-selector overload of `forbidInternalDependencies` requires the origin and destination. The list overload requires every selector on both sides and forbids every direct edge from the union of origins to the union of targets. Same-package dependencies are forbidden when both selectors match that package. A dependency through an intermediate class is only evidence for its individual direct edges.

Missing selectors are reported together with the number of eligible classes and an import hint. The rule checks dependency edges once both sides are present. Dependencies from imported descriptors, such as a package-level annotation from a forbidden package, are retained. Once presence is established, resolved destination types can supply evidence even when the destination type itself was outside the explicit import.

## Internal allowlists and the BFF

`DependencyRules.allowOnlyInternalDependencies` accepts an application package scope, an origin list, and an allowed destination list. Required origins and destinations must match within the scope. It allows the origin's exact package and any matching allowed destination. Other internal targets violate the rule, including targets in a sibling package of the same architectural layer. An empty destination list leaves only the same-package allowance for internal dependencies. External targets are outside this policy. A list of intentionally optional origins may select no classes when the application itself is present.

React BFF Gateway uses the two library checks below. Its native checks separately enforce approved external and same-package API dependencies and require DTOs to be records. The library's scope excludes external edges, so a migration needs to retain those checks. [React BFF Gateway integration](consumer-examples.md#react-bff-gateway)

```java
var bff = "com.dani.bff";
var api = "..api..";
var internalApi = DependencyRules.allowOnlyInternalDependencies(bff + "..", List.of(required(api)),
        List.of(required(bff + ".api.."), required(bff + ".config.."), required(bff + ".dto.."),
                required(bff + ".error.."), required(bff + ".service..")));
var noBackEdges = PackageBoundaries.forbidInternalDependencies(
        List.of("..service..", "..gateway.."), List.of(api));
var bffArchitecture = CompositeArchRule.of(internalApi).and(noBackEdges);
```

## Layer directions

A `LayerRules.Layer` groups named packages. Each required selector must match independently. A layer whose selectors are all optional can be absent. Match each imported package in the application to exactly one layer. Referenced internal packages also need a layer, even when the referenced class is outside the explicit import. Exact reuse of a selector between layers is invalid at construction. Overlap between different patterns is rejected when a package matches both.

`ALLOW_ONLY` permits the listed cross-layer directions and `FORBID_LIST` forbids the listed directions. Direction means origin depends on target. Within-layer dependencies are allowed. An empty allowlist closes cross-layer access, while an empty forbid list still checks ownership. JDK and other external dependencies are ignored by this scoped policy. Use a single direction mode per rule, with no duplicate directions, self directions, or unknown layer names.

Model the directions your service actually uses. This smaller example illustrates the Order Events application's decision to allow application dependencies on API DTOs and persistence. Its merged test also assigns mapping, Kafka, and configuration to explicit layers. Use the complete set of owners before applying the rule to a production import. [Order Events Service integration](consumer-examples.md#order-events-service)

```java
var root = "example.orderevents";
var layers = LayerRules.enforce(root + "..", List.of(
        new LayerRules.Layer("REST", List.of(required(root + ".api"))),
        new LayerRules.Layer("API DTOs", List.of(required(root + ".api.dto.."))),
        new LayerRules.Layer("application", List.of(required(root + ".application.."))),
        new LayerRules.Layer("domain", List.of(required(root + ".domain.."))),
        new LayerRules.Layer("persistence", List.of(required(root + ".infrastructure.persistence..")))),
        LayerRules.Mode.ALLOW_ONLY, List.of(
                new LayerRules.Direction("REST", "API DTOs"),
                new LayerRules.Direction("REST", "application"),
                new LayerRules.Direction("API DTOs", "domain"),
                new LayerRules.Direction("application", "API DTOs"),
                new LayerRules.Direction("application", "domain"),
                new LayerRules.Direction("application", "persistence"),
                new LayerRules.Direction("persistence", "domain")));
```

For migration, choose the application scope you can classify today and expand it as packages become governed. Keep technical configuration out of the selected scope or give it an explicit layer.

## Module ownership, APIs, and permissions

A `ModuleRules.Module` defines ownership selectors, public API selectors within that ownership, and the names of modules it may depend on. Same-module edges are allowed. A cross-module dependency needs direct permission from the origin and must target the destination's API. Permissions do not propagate through other modules. Both ends must be inside the application scope for this check to apply.

An API selector exposes every type in each matching package. Adding a second service there makes it accessible to the same callers. Use a separate ArchUnit rule for type-specific restrictions. Other packages in the module stay internal. An empty API closes inbound access and an empty permission list closes outbound access to other modules. Granting access to a module with an empty API is a configuration error.

Each required ownership selector needs a witness within the application. Required API selectors need a witness in the owning module. If every ownership selector is optional, required API selectors are checked once that module has an ordinary class in the import. The module may still have resolved targets that can be assessed for ownership and visibility. Unclassified or ambiguously owned internal packages fail. Correctly classified dependencies can be checked even when the target is only resolved and another class supplies the required API witness.

The E-commerce module rule allows orders to use the catalog application API and payment to consume order events. Ownership includes subpackages while each exported API matches one exact package. The example uses an illustrative root with the same selectors and permissions as the merged test. [E-commerce integration](consumer-examples.md#e-commerce-adoption)

```java
var root = "example.commerce";
var scope = root + ".[orders|catalog|payment|sharedkernel]..";
var modules = List.of(
        new ModuleRules.Module("orders", List.of(required(root + ".orders..")),
                List.of(required(root + ".orders.application.events")), List.of("catalog", "shared-kernel")),
        new ModuleRules.Module("catalog", List.of(required(root + ".catalog..")),
                List.of(required(root + ".catalog.application")), List.of("shared-kernel")),
        new ModuleRules.Module("payment", List.of(required(root + ".payment..")),
                List.of(), List.of("orders", "shared-kernel")),
        new ModuleRules.Module("shared-kernel", List.of(required(root + ".sharedkernel..")),
                List.of(required(root + ".sharedkernel.domain")), List.of()));
var modulePolicy = ModuleRules.enforce(scope, modules);
```

Spring Modulith Order Platform uses `ApplicationModules.verify()` for module boundaries, cycles and named interfaces. Its library rules govern domain dependencies and application-to-infrastructure edges. The dependency exclusion belongs to that consumer's verified graph. [Spring Modulith Order Platform integration](consumer-examples.md#spring-modulith-order-platform)

## Domain independence

`DependencyRules.keepDomainIndependent` checks direct edges from domain scopes. Internal forbidden selectors are scoped to the application and carry presence requirements. External forbidden patterns apply only outside the application. They never require the framework to be installed or imported. An optional internal selector is useful for an adapter that may be absent from a Maven variant. Supply at least one internal or external restriction.

Use this rule where the domain is intended to stay independent of framework and infrastructure packages. In Order Platform, four modules require a domain and an optional wildcard covers a future pricing domain. Identity Service keeps a persistence-aware JPA domain. It uses direct package dependency bans and asserts that generated OpenAPI and MapStruct bytecode is in the import. [Order Platform integration](consumer-examples.md#spring-modulith-order-platform) · [Identity Service integration](consumer-examples.md#identity-service)

```java
var root = "example.billing";
var domainIndependence = DependencyRules.keepDomainIndependent(root + "..",
        List.of(required(root + ".domain..")),
        List.of(required(root + ".application.."), optional(root + ".adapter.persistence..")),
        List.of("org.springframework..", "jakarta.persistence.."));
```

Framework package restrictions, API-to-repository rules, and adapter visibility can be expressed with these policies or ordinary ArchUnit conditions. The library API has no Spring-specific rule types or runtime module discovery.

## Package group and module cycles

`CycleRules.noPackageCycles("example.shop..", "example.shop.(*)..")` checks cycles between slices such as `ordering` and `catalog`. With more than one capture, the ordered tuple of captured values is the slice identifier. `(*)` captures within a package segment and `(**)` may span multiple segments. No capture is invalid. The grouping and application selectors must each match an ordinary class inside the application. Other unmatched classes and all classes outside the scope are ignored for capture-based grouping.

`CycleRules.noModuleCycles(scope, modules)` groups by the explicit names in a module manifest and checks required scope selectors and exclusive ownership. It checks topology independently of API and permission configuration. Compose it with `ModuleRules.enforce` when both policies matter.

Both use ArchUnit's native slice graph. A configured `cycles.maxNumberToDetect` must be a positive integer. Invalid limits produce an ordinary violation. When detection reaches a positive limit, the rule’s own failure report preserves the native notice. A composite still reports the detected cycles. Only assigned classes in the supplied import participate. A cycle follows direct bytecode edges between participating slices and reports the native evidence. An excluded class can remove an edge or a slice. Import the relevant artifact or fix the import options when required-package checks report an incomplete scope. Native cycle reporting limits still apply. [ArchUnit slice rules](https://www.archunit.org/userguide/html/000_Index.html#_slices)

## Diagnosing failures and limits

Constructors and factories throw `IllegalArgumentException` for invalid declarations such as null, blank or malformed selectors, null list entries and duplicate selectors within a role. Layer and module names must be nonblank and have no surrounding whitespace. `LayerRules.enforce` checks that directions name declared layers. `ModuleRules.enforce` checks that permissions name declared modules with APIs.

For a configured rule, `evaluate(classes)` returns an ArchUnit result and `check(classes)` throws `AssertionError` on violations. A failed presence or ownership check can prevent the rule from checking dependencies or cycles. Correct the scope and rerun the rule.

| Symptom | What to check |
| --- | --- |
| Missing required package | Compare the flagged selector with the compiled package name. Check the reported eligible-class count, reactor classpath, and import options. Package descriptors can contribute dependencies but never satisfy ordinary class presence. |
| Ambiguous or unclassified package | Check the scope and all ownership selectors for an overlap or gap. Fix ownership before assessing direction or visibility. |
| Forbidden dependency | Follow the ArchUnit dependency description and source location. Confirm that the consumer imported the intended class and that the origin was expected to access the destination. |
| Unauthorized module access | Check whether the origin lists the target module. If it does, check whether the target package is part of that module's API. |
| Detected cycle | Follow the dependencies between the named slices or modules. Check the native reporting limit when reviewing a partial list of cycles. |
| Rule passes unexpectedly | Assert a known imported class in each intended package. A valid but incorrect selector can match another real package, and an excluded class can remove an edge or slice from the evidence. |
| No annotation-based tests run | Check the `@AnalyzeClasses` scope, `@ArchTest` declaration, and the ArchUnit test engine on the consumer test classpath. |

Rely on the kind of failure, the relevant selector or owners, and native dependency evidence where applicable. Exact wording, ordering and report formatting can change. Static bytecode checks cannot verify runtime injection, reflection by name, message delivery or transaction behavior.

## Compatibility

The library targets Java 21 and uses ArchUnit 1.5.1. [Hosted verification for 1.0.0](https://github.com/DanieleMasone/enterprise-architecture-rules/actions/runs/50161815220) passed the producer and packaged-consumer tests and artifact audits on Java 21 and 25, then deployed Pages. On JDK 25 the consumer checks application bytecode at release 25. Broader ArchUnit versions require separate verification. See the [compatibility policy](release.md#compatibility-policy) for the public API and versioning rules.

## Generated documentation and resources

- Compare the [five published integrations](consumer-examples.md#published-100-integrations) and follow their links to the merged tests and hosted runs.
- Read the [public Javadoc](https://danielemasone.github.io/enterprise-architecture-rules/javadoc/) for factory and configuration contracts and the [JaCoCo report](https://danielemasone.github.io/enterprise-architecture-rules/coverage/) for coverage by source file.
- See the [product decision](adr/0002-enterprise-architecture-policies.md) for the architecture and the [release process](release.md) for delivery and bundle inspection.
