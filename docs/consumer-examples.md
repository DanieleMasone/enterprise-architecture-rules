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
| HTTP backend for a frontend | Restrict internal HTTP API dependencies and prevent reverse edges | [BFF allowlist](user-guide.md#internal-allowlists-and-the-bff) |
| Event-driven service | Keep use cases and transport adapters directional | [Layer directions](user-guide.md#layer-directions) |
| Modular monolith | Declare which modules may call each public API | [Ecommerce and Spring Modulith](user-guide.md#module-ownership-apis-and-permissions) |
| Clean or hexagonal application | Keep unwanted framework and infrastructure packages outside the domain | [Domain independence](user-guide.md#domain-independence) |


## Production bytecode checks

The readiness audit compiled public snapshots with their existing Wrappers and evaluated the assembled library on the resulting classes. These checks cover static architecture. Runtime integration tests are part of the individual applications.

| Reference snapshot | Imported classes | Verified policies |
| --- | ---: | --- |
| [React BFF Gateway](https://github.com/DanieleMasone/react-bff-gateway/commit/0e0cff90a8deed903c52f925524b0447995309f9) | 21 | HTTP API allowlist and reverse-edge bans |
| [Modular Monolith E-commerce](https://github.com/DanieleMasone/modular-monolith-ecommerce/commit/bcf921b77a05cc3fd89c4ad41716c79cbe830f91) | 70 | Catalog application API, order event access, and acyclic module dependencies |
| [Spring Modulith Order Platform](https://github.com/DanieleMasone/spring-modulith-order-platform/commit/3c4f1b076c7d9850946a3dd799ea8f1080049d53) | 99 | Independent domain models and acyclic package slices alongside the existing Modulith checks |

## E-commerce adoption

After the snapshot audit, Modular Monolith E-commerce added [0.1.0 at test scope](https://github.com/DanieleMasone/modular-monolith-ecommerce/blob/5a07653c983077b318262c85bc443bdbba282e56/ecommerce-app/pom.xml) alongside eight native ArchUnit rules. Its [merged architecture test](https://github.com/DanieleMasone/modular-monolith-ecommerce/blob/5a07653c983077b318262c85bc443bdbba282e56/ecommerce-app/src/test/java/com/dmasone/identity/ecommerceapp/architecture/ArchitectureRulesTest.java) uses `ModuleRules.enforce` to let orders call `catalog.application` and payment consume `orders.application.events`. Payment has no permission to call catalog. Both API selectors match exact packages. The native rules continue to check concerns outside the four selected modules, including bootstrap dependencies. [Consumer CI](https://github.com/DanieleMasone/modular-monolith-ecommerce/actions/runs/50002223226) passed on the merged commit.

A disposable copy of that commit used the 1.0.0 candidate on Java 21. All 36 tests passed with zero failures, errors or skips. The suite included 10 unit tests, 9 architecture tests and 17 PostgreSQL and Redis integration tests using the approved rootless Podman environment. In a separate run, all 9 architecture tests compiled against 0.1.0 also passed with the candidate. The application repository still declares 0.1.0 at test scope.
