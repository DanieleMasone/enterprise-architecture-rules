# Consumer examples

Use the library at test scope. Start with one known boundary, then add dependencies and topology rules once the test imports every participating artifact. The [User Guide](user-guide.md) describes import and selector semantics.

## A modular Maven application

This complete Jupiter test models an ordering artifact that depends on a catalog artifact. Both artifacts must be on the test classpath. Ordering can use catalog’s API. Catalog’s storage packages stay internal, and the two modules must remain acyclic.

```java
import static io.github.danielemasone.archrules.PackageSelector.required;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.CompositeArchRule;
import io.github.danielemasone.archrules.CycleRules;
import io.github.danielemasone.archrules.ModuleRules;
import io.github.danielemasone.archrules.ModuleRules.Module;
import java.util.List;
import org.junit.jupiter.api.Test;

class OrderingArchitectureTest {
    @Test
    void orderingUsesTheCatalogApi() {
        var scope = "example.shop..";
        var modules = List.of(
                new Module("ordering", List.of(required("example.shop.ordering..")),
                        List.of(required("example.shop.ordering.usecase..")), List.of("catalog")),
                new Module("catalog", List.of(required("example.shop.catalog..")),
                        List.of(required("example.shop.catalog.api..")), List.of()));

        var production = new ClassFileImporter()
                .withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages("example.shop");

        CompositeArchRule.of(ModuleRules.enforce(scope, modules))
                .and(CycleRules.noModuleCycles(scope, modules))
                .as("protect the catalog and ordering modules")
                .check(production);
    }
}
```

The packaged Maven fixture exercises this arrangement across two compiled artifacts and loads the assembled library JAR from the isolated consumer repository. It also checks that a direct call to catalog storage reports a module API violation. Run it as part of [local verification](../README.md#local-verification). Tests can use `@ArchTest` with the same `ArchRule` composition. [Annotation-based integration](user-guide.md#running-and-composing-rules)

The [compatibility gate](release.md#compatibility-policy) runs these same Jupiter and ArchUnit fixture tests against the candidate after compiling them with the published library. This checks callers that upgrade the dependency without recompiling their architecture tests.

## Adapt the policy to the application

| Architecture | Useful starting rule | Example |
| --- | --- | --- |
| HTTP backend for a frontend | Restrict internal HTTP API dependencies and prevent reverse edges | [React BFF Gateway](#react-bff-gateway) |
| Event-driven service | Assign package ownership and allow specific dependency directions | [Order Events Service](#order-events-service) |
| Modular monolith | Declare which modules may call each public API or extend framework-provided checks | [E-commerce](#e-commerce-adoption), [Order Platform](#spring-modulith-order-platform) |
| Layered REST service | Guard controller, mapper, service and persistence boundaries | [Identity Service](#identity-service) |


## Production bytecode checks

The original readiness audit compiled public snapshots and checked their bytecode with a locally assembled library. These were static architecture checks before the published integrations below.

| Reference snapshot | Imported classes | Verified policies |
| --- | ---: | --- |
| [React BFF Gateway](https://github.com/DanieleMasone/react-bff-gateway/commit/0e0cff90a8deed903c52f925524b0447995309f9) | 21 | HTTP API allowlist and reverse-edge bans |
| [Modular Monolith E-commerce](https://github.com/DanieleMasone/modular-monolith-ecommerce/commit/bcf921b77a05cc3fd89c4ad41716c79cbe830f91) | 70 | Catalog application API, order event access, and acyclic module dependencies |
| [Spring Modulith Order Platform](https://github.com/DanieleMasone/spring-modulith-order-platform/commit/3c4f1b076c7d9850946a3dd799ea8f1080049d53) | 99 | Independent domain models and acyclic package slices alongside the existing Modulith checks |

## Published 1.0.0 integrations

All five applications declare Enterprise Architecture Rules 1.0.0 at Maven test scope. Their Java 21 verification and Pages deployments passed on the commits below. The counts come from those runs and describe the applications' suites.

| Consumer | Java tests | Architecture tests included |
| --- | ---: | ---: |
| [Modular Monolith E-commerce](#e-commerce-adoption) | 36 | 9 |
| [React BFF Gateway](#react-bff-gateway) | 39 | 4 |
| [Order Events Service](#order-events-service) | 25 | 5 |
| [Spring Modulith Order Platform](#spring-modulith-order-platform) | 48 | 3 |
| [Identity Service](#identity-service) | 47 | 5 |

Each run reported zero test failures, errors or skips. E-commerce, React BFF, Order Events and Identity Service use ArchUnit 1.5.1. Order Platform retains Spring Modulith's ArchUnit 1.4.2 under the scoped arrangement below.

### E-commerce adoption

The multi-module application imports production classes under `com.dmasone.identity` with `@AnalyzeClasses` and excludes test classes. The test-scoped dependency lives in `ecommerce-app`, which can see the business modules on its test classpath.

One `@ArchTest` uses `ModuleRules.enforce` for catalog, orders, payment and shared kernel. Orders can use `catalog.application`. Payment can consume `orders.application.events` and has no permission to call catalog. Catalog, orders and payment may depend on `sharedkernel.domain`. These three API selectors match exact packages, and payment exposes no API. The eight native ArchUnit tests cover shared-kernel independence, domain restrictions, orders-to-payment and catalog persistence restrictions, bootstrap boundaries, and the payment listener's dependency on the order event. The module policy governs direct dependencies within the four business modules. The native bootstrap checks also cover the application module.

[Merged commit](https://github.com/DanieleMasone/modular-monolith-ecommerce/commit/6a773e27ae2a7ab4fb559b599800f2173679af1a) · [Architecture test](https://github.com/DanieleMasone/modular-monolith-ecommerce/blob/6a773e27ae2a7ab4fb559b599800f2173679af1a/ecommerce-app/src/test/java/com/dmasone/identity/ecommerceapp/architecture/ArchitectureRulesTest.java) · [Consumer documentation](https://github.com/DanieleMasone/modular-monolith-ecommerce/blob/6a773e27ae2a7ab4fb559b599800f2173679af1a/docs/testing.md) · [Hosted CI](https://github.com/DanieleMasone/modular-monolith-ecommerce/actions/runs/50252773535)

Earlier, the [0.1.0 integration](https://github.com/DanieleMasone/modular-monolith-ecommerce/blob/5a07653c983077b318262c85bc443bdbba282e56/ecommerce-app/pom.xml) introduced the [module rule alongside the eight native checks](https://github.com/DanieleMasone/modular-monolith-ecommerce/blob/5a07653c983077b318262c85bc443bdbba282e56/ecommerce-app/src/test/java/com/dmasone/identity/ecommerceapp/architecture/ArchitectureRulesTest.java). [CI for that integration](https://github.com/DanieleMasone/modular-monolith-ecommerce/actions/runs/50002223226) passed. During release preparation, a disposable copy of that earlier revision ran 10 unit, 9 architecture and 17 PostgreSQL and Redis integration tests against the 1.0.0 candidate on Java 21 with rootless Podman. All 36 passed with zero failures, errors or skips. In a separate run, the nine architecture tests compiled against 0.1.0 also passed with the candidate. The merged revision linked above declares the published 1.0.0 dependency.

### React BFF Gateway

This HTTP backend for a frontend imports `com.dani.bff` with test classes excluded. Its Jupiter tests use `DependencyRules.allowOnlyInternalDependencies` to require the API origin and the API, configuration, DTO, error and service destinations. `PackageBoundaries.forbidInternalDependencies` requires the service, gateway and API packages and prevents service or gateway code from depending on the API.

The internal allowlist gives each origin its own exact package and governs targets inside the application scope. A native dependency check preserves the API's approved external packages (Java, Spring, Reactor and Swagger annotations) and applies the explicit internal destination list to exact-package edges. Another native check requires DTO classes to be Java records.

[Merged commit](https://github.com/DanieleMasone/react-bff-gateway/commit/7a8b843630d406504211f1e02ac0d5e90d942f89) · [Architecture test](https://github.com/DanieleMasone/react-bff-gateway/blob/7a8b843630d406504211f1e02ac0d5e90d942f89/src/test/java/com/dani/bff/architecture/ArchitectureTest.java) · [Consumer documentation](https://github.com/DanieleMasone/react-bff-gateway/blob/7a8b843630d406504211f1e02ac0d5e90d942f89/.github/pages/user-guide/quality-and-troubleshooting.html) · [Hosted CI](https://github.com/DanieleMasone/react-bff-gateway/actions/runs/50256668859)

### Order Events Service

The Kafka-backed order service imports its production root with tests excluded. A Jupiter assertion checks representative compiled classes, including `OrderMapperImpl` generated by MapStruct, and checks that test classes stay out of the import.

`LayerRules.enforce` assigns the application root and configuration, REST, API DTOs, application, domain, Kafka, mapping and persistence to eight layers with required selectors. `ALLOW_ONLY` permits these direct cross-layer dependencies:

| Origin | Allowed targets |
| --- | --- |
| Bootstrap and configuration, domain | No cross-layer targets |
| REST | API DTOs, application |
| API DTOs | Domain |
| Application | API DTOs, domain, mapping, persistence |
| Kafka | Application, domain, persistence |
| Mapping | API DTOs, domain, persistence |
| Persistence | Domain |

The application intentionally uses API DTOs, mapping and persistence. Separate native checks restrict the domain's external dependencies to `java.*`, confine Kafka APIs to its adapter, and require `EventPublisher` to be an interface whose dependencies are domain or Java platform types. These bytecode checks cover dependency directions and the publisher contract. Delivery behavior is exercised by the service's other tests.

[Merged commit](https://github.com/DanieleMasone/order-events-service/commit/67c3aaa416644798908b14f952e5d5191f55c90a) · [Architecture test](https://github.com/DanieleMasone/order-events-service/blob/67c3aaa416644798908b14f952e5d5191f55c90a/src/test/java/com/github/danielemasone/orderevents/architecture/ArchitectureTest.java) · [Consumer documentation](https://github.com/DanieleMasone/order-events-service/blob/67c3aaa416644798908b14f952e5d5191f55c90a/docs/user-guide.md) · [Hosted CI](https://github.com/DanieleMasone/order-events-service/actions/runs/50259989259)

### Spring Modulith Order Platform

The modular monolith uses `ApplicationModules.verify()` for inter-module boundaries, cycles and named interfaces. Its Modulith model ignores generated packages. The complementary Jupiter tests import production classes under `com.example.orderplatform` with tests excluded, including generated OpenAPI types.

`DependencyRules.keepDomainIndependent` requires domain packages in customers, orders, payments and notifications. Pricing intentionally has no domain package. An optional domain wildcard covers a future pricing domain. The rule bars domain dependencies on generated packages, infrastructure, application packages, Spring, Jakarta Persistence and Hibernate. `PackageBoundaries.forbidInternalDependencies` requires application and infrastructure packages in all five modules, including pricing, and bars direct application-to-infrastructure dependencies.

The consumer excludes `com.tngtech.archunit:archunit` only from its test-scoped Enterprise Architecture Rules dependency. That preserves the ArchUnit 1.4.2 selected by Spring Modulith 2.1.3. The successful run verifies this specific Java 21 combination. The library declares ArchUnit 1.5.1.

[Merged commit](https://github.com/DanieleMasone/spring-modulith-order-platform/commit/33a3a3b3139963a07a8748eaaf981133211ab252) · [Architecture test](https://github.com/DanieleMasone/spring-modulith-order-platform/blob/33a3a3b3139963a07a8748eaaf981133211ab252/src/test/java/com/example/orderplatform/ApplicationModulesTest.java) · [Consumer documentation](https://github.com/DanieleMasone/spring-modulith-order-platform/blob/33a3a3b3139963a07a8748eaaf981133211ab252/src/site/user-guide/index.html) · [Hosted CI](https://github.com/DanieleMasone/spring-modulith-order-platform/actions/runs/50301259224)

### Identity Service

This layered Spring Boot service uses a persistence-aware JPA domain. The Jupiter test imports production bytecode from the application class's code-source location. It asserts the presence of controllers, generated OpenAPI interfaces and models, the MapStruct mapper and its generated implementation, the service, a domain model, a repository and infrastructure. It also checks that the architecture test class is absent.

Four `PackageBoundaries.forbidInternalDependencies` checks block direct dependencies from controllers to repositories, from domain models and repositories to API, service or infrastructure packages, from domain models to repositories, and from mappers to controllers, services or repositories. Required selectors keep missing packages visible. The rules preserve JPA in the domain and guard these internal package boundaries.

[Merged commit](https://github.com/DanieleMasone/identity-service/commit/51f03db13e6a83d66012048366ffc34ad3852d89) · [Architecture test](https://github.com/DanieleMasone/identity-service/blob/51f03db13e6a83d66012048366ffc34ad3852d89/src/test/java/com/dmasone/identity/architecture/IdentityArchitectureTest.java) · [Consumer documentation](https://github.com/DanieleMasone/identity-service/blob/51f03db13e6a83d66012048366ffc34ad3852d89/docs/user-guide/testing.html) · [Hosted CI](https://github.com/DanieleMasone/identity-service/actions/runs/50301762838)
