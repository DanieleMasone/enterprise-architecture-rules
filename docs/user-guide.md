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

The BFF allows its HTTP API to use configuration, DTOs, errors, and orchestration. It keeps both orchestration and the downstream gateway independent of the HTTP API. The following composition preserves the existing third-party allowance with a native rule. Keep the BFF's DTO record check in its existing tests. [React BFF Gateway architecture tests](https://github.com/DanieleMasone/react-bff-gateway/blob/HEAD/src/test/java/com/dani/bff/architecture/ArchitectureTest.java)

```java
var bff = "com.dani.bff";
var api = bff + ".api..";
var internalApi = DependencyRules.allowOnlyInternalDependencies(bff + "..", List.of(required(api)),
        List.of(required(api), required(bff + ".config.."), required(bff + ".dto.."),
                required(bff + ".error.."), required(bff + ".service..")));
var noBackEdges = PackageBoundaries.forbidInternalDependencies(
        List.of(bff + ".service..", bff + ".gateway.."), List.of(api));
var apiDependencies = com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes()
        .that().resideInAPackage(api)
        .should().onlyDependOnClassesThat().resideInAnyPackage(bff + "..",
                "io.swagger.v3.oas.annotations..", "java..", "org.springframework..", "reactor..");
var bffArchitecture = CompositeArchRule.of(internalApi).and(noBackEdges).and(apiDependencies);
```

## Layer directions

A `LayerRules.Layer` groups named packages. Each required selector must match independently. A layer whose selectors are all optional can be absent. Match each imported package in the application to exactly one layer. Referenced internal packages also need a layer, even when the referenced class is outside the explicit import. Exact reuse of a selector between layers is invalid at construction. Overlap between different patterns is rejected when a package matches both.

`ALLOW_ONLY` permits the listed cross-layer directions and `FORBID_LIST` forbids the listed directions. Direction means origin depends on target. Within-layer dependencies are allowed. An empty allowlist closes cross-layer access, while an empty forbid list still checks ownership. JDK and other external dependencies are ignored by this scoped policy. Use a single direction mode per rule, with no duplicate directions, self directions, or unknown layer names.

For an event-driven service, separate inbound REST and messaging handlers, use cases, and outbound adapters. This illustrative package layout follows Order Events Service's REST, persistence, Kafka, and consumer responsibilities. Assign the actual project packages before enabling full ownership checks. [Order Events Service architecture](https://github.com/DanieleMasone/order-events-service#architecture)

```java
var root = "example.orderevents";
var layers = LayerRules.enforce(root + "..", List.of(
        new LayerRules.Layer("inbound", List.of(required(root + ".http.."), optional(root + ".events.inbound.."))),
        new LayerRules.Layer("use cases", List.of(required(root + ".application.."))),
        new LayerRules.Layer("model", List.of(required(root + ".model.."))),
        new LayerRules.Layer("outbound", List.of(required(root + ".persistence.."), optional(root + ".events.outbound..")))),
        LayerRules.Mode.ALLOW_ONLY, List.of(
                new LayerRules.Direction("inbound", "use cases"),
                new LayerRules.Direction("use cases", "model"),
                new LayerRules.Direction("use cases", "outbound"),
                new LayerRules.Direction("outbound", "model")));
```

For migration, choose the application scope you can classify today and expand it as packages become governed. Keep technical configuration out of the selected scope or give it an explicit layer.

## Module ownership, APIs, and permissions

A `ModuleRules.Module` defines ownership selectors, public API selectors within that ownership, and the names of modules it may depend on. Same-module edges are allowed. A cross-module dependency needs direct permission from the origin and must target the destination's API. Permissions do not propagate through other modules. Both ends must be inside the application scope for this check to apply.

An API selector exposes every type in each matching package. Adding a second service there makes it accessible to the same callers. Use a separate ArchUnit rule for type-specific restrictions. Other packages in the module stay internal. An empty API closes inbound access and an empty permission list closes outbound access to other modules. Granting access to a module with an empty API is a configuration error.

Each required ownership selector needs a witness within the application. Required API selectors need a witness in the owning module. If every ownership selector is optional, required API selectors are checked once that module has an ordinary class in the import. The module may still have resolved targets that can be assessed for ownership and visibility. Unclassified or ambiguously owned internal packages fail. Correctly classified dependencies can be checked even when the target is only resolved and another class supplies the required API witness.

This ecommerce example uses illustrative package names. Ordering can reserve stock via the catalog application API and publish via the shared event port. A payment listener may consume the order event through its public event package. Ordering has no dependency on payments. Selectors can be mapped to the actual API packages without imposing one layout across modules. [Modular Monolith E-commerce architecture](https://github.com/DanieleMasone/modular-monolith-ecommerce#architecture)

```java
var root = "example.commerce";
var scope = root + ".[orders|catalog|payment|sharedkernel]..";
var modules = List.of(
        new ModuleRules.Module("orders", List.of(required(root + ".orders..")),
                List.of(required(root + ".orders.events..")), List.of("catalog", "shared kernel")),
        new ModuleRules.Module("catalog", List.of(required(root + ".catalog..")),
                List.of(required(root + ".catalog.application.stock..")), List.of("shared kernel")),
        new ModuleRules.Module("payments", List.of(required(root + ".payment..")),
                List.of(), List.of("orders", "shared kernel")),
        new ModuleRules.Module("shared kernel", List.of(required(root + ".sharedkernel..")),
                List.of(required(root + ".sharedkernel.events..")), List.of()));
var boundaries = ModuleRules.enforce(scope, modules);
var moduleTopology = CycleRules.noModuleCycles(scope, modules);
var modulePolicy = CompositeArchRule.of(boundaries).and(moduleTopology);
```

Spring Modulith applications can keep `ApplicationModules.of(…).verify()` as their application-module check. For example, Order Platform explicitly exposes `api`, validates customers and pricing through synchronous APIs, and uses domain events for downstream collaboration. A package policy can add independent import-presence or domain restrictions alongside the Modulith tests. [Spring Modulith Order Platform architecture](https://github.com/DanieleMasone/spring-modulith-order-platform#architecture)

## Domain independence

`DependencyRules.keepDomainIndependent` checks direct edges from domain scopes. Internal forbidden selectors are scoped to the application and carry presence requirements. External forbidden patterns apply only outside the application. They never require the framework to be installed or imported. An optional internal selector is useful for an adapter that may be absent from a Maven variant. Supply at least one internal or external restriction.

For a clean or hexagonal application with isolated domain models, this rule keeps use cases, persistence adapters, and selected framework packages out of the domain. Split selectors by the consumer's package structure. In Order Platform, the analogous separation lives inside each module. Identity Service intentionally uses persistence-aware domain entities with Spring Data JPA. A domain ban on JPA there would conflict with its model. Policies such as an internal API allowlist can still protect its layer boundaries. [Order Platform architecture](https://github.com/DanieleMasone/spring-modulith-order-platform#architecture), [Identity Service design](https://github.com/DanieleMasone/identity-service#architecture-overview)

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

- Use the [consumer examples](consumer-examples.md) to start with a BFF, event-driven service, or modular monolith.
- Read the [public Javadoc](https://danielemasone.github.io/enterprise-architecture-rules/javadoc/) for factory and configuration contracts and the [JaCoCo report](https://danielemasone.github.io/enterprise-architecture-rules/coverage/) for coverage by source file.
- See the [product decision](adr/0002-enterprise-architecture-policies.md) for the architecture and the [release process](release.md) for delivery and bundle inspection.
