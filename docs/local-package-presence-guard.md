# Local package-presence guard

Use this helper in test sources when a forbidden dependency rule requires both endpoint packages to exist. It uses the consumer’s existing ArchUnit and JUnit Jupiter dependencies. The Phase 3 pilots validated this approach in an ordinary Jupiter suite and an annotation-based ArchUnit suite.

## Helper

```java
package com.example.architecture;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.PackageMatcher;
import com.tngtech.archunit.lang.ArchRule;
import java.util.List;

final class PackagePresenceGuard {
    private PackagePresenceGuard() {
    }

    static void check(JavaClasses scope, String origin, String target, ArchRule nativeRule) {
        List<String> packages = scope.stream()
                .filter(type -> !type.getSimpleName().equals("package-info") && !type.getSimpleName().equals("module-info"))
                .map(JavaClass::getPackageName).toList();
        assertAll("Required package endpoints",
                () -> require(packages, "origin", origin),
                () -> require(packages, "target", target));
        nativeRule.check(scope);
    }

    private static void require(List<String> packages, String role, String selector) {
        var matcher = PackageMatcher.of(selector);
        assertTrue(packages.stream().anyMatch(matcher::matches),
                () -> "Missing " + role + " package matching '" + selector
                        + "' in the supplied ArchUnit import (" + packages.size() + " eligible classes)");
    }
}
```

## Ordinary Jupiter test

```java
package com.example.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

class ArchitectureTest {
    @Test
    void applicationDoesNotDependOnWeb() {
        String origin = "com.example.orders.application..";
        String target = "com.example.orders.web..";
        var scope = new ClassFileImporter()
                .withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages("com.example.orders");
        var rule = noClasses().that().resideInAPackage(origin)
                .should().dependOnClassesThat().resideInAPackage(target);

        PackagePresenceGuard.check(scope, origin, target, rule);
    }
}
```

## Annotation-based ArchUnit test

Use an `@ArchTest` method with the consumer’s existing ArchUnit JUnit integration. ArchUnit supplies the imported scope.

```java
package com.example.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ImportOption.DoNotIncludeTests;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;

@AnalyzeClasses(packages = "com.example.orders", importOptions = DoNotIncludeTests.class)
class ModuleArchitectureTest {
    @ArchTest
    static void applicationDoesNotDependOnWeb(JavaClasses scope) {
        String origin = "com.example.orders.application..";
        String target = "com.example.orders.web..";
        var rule = noClasses().that().resideInAPackage(origin)
                .should().dependOnClassesThat().resideInAPackage(target);

        PackagePresenceGuard.check(scope, origin, target, rule);
    }
}
```

## Behavior and limits

- Both selectors are checked on each call. If either is missing, the failure identifies its role, pattern, and the number of eligible imported classes. If both are missing, `assertAll` reports both. Reusing the helper with a different import recomputes presence from that import.
- `package-info` and `module-info` are excluded from the presence count. Once both endpoints are present, the original rule receives the full scope. Any package-annotation dependency that native ArchUnit reports stays visible.
- Use selectors that match the native rule’s scope. A combined selector such as `..[orders|payment]..` requires at least one match across the two packages. Two independent presence checks would express a stronger policy.
- A match establishes presence in the supplied scope. An incomplete import can still contain enough classes to pass, and a valid selector that matches the wrong existing package can also pass. Use ordinary native rules for targets whose absence is legitimate.
