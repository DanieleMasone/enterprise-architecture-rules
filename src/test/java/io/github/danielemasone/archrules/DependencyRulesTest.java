package io.github.danielemasone.archrules;

import static io.github.danielemasone.archrules.NativeArchUnitBaselineTest.importOnly;
import static io.github.danielemasone.archrules.NativeArchUnitBaselineTest.nativeDependencyRule;
import static io.github.danielemasone.archrules.PackageSelector.optional;
import static io.github.danielemasone.archrules.PackageSelector.required;
import static io.github.danielemasone.archrules.PolicyTestSupport.API;
import static io.github.danielemasone.archrules.PolicyTestSupport.APP;
import static io.github.danielemasone.archrules.PolicyTestSupport.CATALOG;
import static io.github.danielemasone.archrules.PolicyTestSupport.DOMAIN;
import static io.github.danielemasone.archrules.PolicyTestSupport.SERVICE;
import static io.github.danielemasone.archrules.PolicyTestSupport.SHOP;
import static io.github.danielemasone.archrules.PolicyTestSupport.STORAGE;
import static io.github.danielemasone.archrules.PolicyTestSupport.details;
import static io.github.danielemasone.archrules.PolicyTestSupport.singleViolation;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tngtech.archunit.lang.ArchRule;
import io.github.danielemasone.archrules.fixtures.framework.FrameworkModel;
import io.github.danielemasone.archrules.fixtures.shop.catalog.api.CatalogApi;
import io.github.danielemasone.archrules.fixtures.shop.catalog.storage.StockLedger;
import io.github.danielemasone.archrules.fixtures.shop.ordering.domain.Order;
import io.github.danielemasone.archrules.fixtures.shop.ordering.service.OrderService;
import io.github.danielemasone.archrules.fixtures.shop.ordering.service.impl.OrderDelegate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class DependencyRulesTest {

    @Test
    void allowlistAllowsSamePackageSelectedInternalDestinationsAndExternalTypes() {
        var scope = importOnly(OrderService.class, OrderService.UsesOwnPackage.class, CatalogApi.class, StockLedger.class);
        assertTrue(nativeDependencyRule(SERVICE, API).evaluate(scope).hasViolation());
        assertTrue(nativeDependencyRule(SERVICE, "java.lang").evaluate(scope).hasViolation());
        DependencyRules.allowOnlyInternalDependencies(APP, List.of(required(SERVICE)), List.of(required(API)))
                .check(scope);
    }

    @Test
    void allowlistIgnoresMatchingOriginsOutsideTheApplication() {
        var scope = importOnly(OrderService.class, CatalogApi.class, StockLedger.class);
        assertTrue(nativeDependencyRule(SERVICE, API).evaluate(scope).hasViolation());
        var rule = DependencyRules.allowOnlyInternalDependencies(CATALOG, List.of(required(APP)), List.of());
        singleViolation(rule, scope, CatalogApi.class.getName(), StockLedger.class.getName(), "calls method");
    }

    @Test
    void allowlistRejectsUnlistedInternalTargetsEvenIfOnlyTheReferenceIsImported() {
        var rule = DependencyRules.allowOnlyInternalDependencies(APP, List.of(required(SERVICE)), List.of());
        var scope = importOnly(OrderService.class);
        assertFalse(scope.contain(CatalogApi.class));
        assertEquals(details(nativeDependencyRule(SERVICE, API), scope), details(rule, scope));
        singleViolation(rule, scope, "calls method", CatalogApi.class.getName() + ".reserve", "(OrderService.java:");
    }

    @Test
    void allowlistRequiresExplicitPermissionForDifferentPackagesWithinOneLayer() {
        var scope = importOnly(OrderService.CallsSiblingPackage.class, OrderDelegate.class);
        var closed = DependencyRules.allowOnlyInternalDependencies(APP, List.of(required(SERVICE)), List.of());
        singleViolation(closed, scope, "has type", OrderDelegate.class.getName());

        var open = DependencyRules.allowOnlyInternalDependencies(APP, List.of(required(SERVICE)),
                List.of(required(SERVICE + "..")));
        open.check(scope);
    }

    @Test
    void checksEveryRequiredSelectorInsideTheApplicationOnEachEvaluation() {
        var origin = new ArrayList<>(List.of(required(SERVICE), optional(DOMAIN)));
        var rule = DependencyRules.allowOnlyInternalDependencies(APP, origin, List.of(required(API), optional(STORAGE)));
        origin.clear();
        rule.check(importOnly(OrderService.class, CatalogApi.class));
        singleViolation(rule, importOnly(OrderService.class), "Missing allowed destination package", API);
        rule.check(importOnly(OrderService.class, CatalogApi.class));

        var outOfScope = DependencyRules.allowOnlyInternalDependencies(APP, List.of(required(SERVICE)),
                List.of(required(FrameworkModel.class.getPackageName())));
        singleViolation(outOfScope, importOnly(OrderService.class, FrameworkModel.class),
                "Missing allowed destination package", FrameworkModel.class.getPackageName());
        var empty = details(rule.allowEmptyShould(true), importOnly());
        assertEquals(3, empty.size(), empty::toString);
    }

    @Test
    void diagnosesARequiredOriginThatDisappearsWhileTheDestinationRemainsPresent() {
        var scope = importOnly(Order.class, CatalogApi.class);
        var rule = DependencyRules.allowOnlyInternalDependencies(APP, List.of(required(SERVICE)),
                List.of(required(API)));
        singleViolation(rule, scope, "Missing origin package", SERVICE);
    }

    @Test
    void optionalOriginsAndDestinationsMayBeAbsentButApplyToResolvedTargets() {
        var rule = DependencyRules.allowOnlyInternalDependencies(APP, List.of(optional(SERVICE)), List.of(optional(API)));
        rule.check(importOnly(Order.class));
        rule.check(importOnly(OrderService.class));
        singleViolation(rule, importOnly(OrderService.CallsInternal.class), StockLedger.class.getName());
    }

    @Test
    void rejectsMalformedEmptyNullAndDuplicateConfiguration() {
        assertThrows(IllegalArgumentException.class, () -> required("example...app"));
        assertThrows(IllegalArgumentException.class, () -> optional(" "));
        assertThrows(IllegalArgumentException.class, () -> optional(null));
        assertThrows(IllegalArgumentException.class,
                () -> DependencyRules.allowOnlyInternalDependencies(APP, List.of(), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> DependencyRules.allowOnlyInternalDependencies(APP, List.of(required(SERVICE)), null));
        assertThrows(IllegalArgumentException.class,
                () -> DependencyRules.allowOnlyInternalDependencies(APP, Arrays.asList(required(SERVICE), null), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> DependencyRules.allowOnlyInternalDependencies(APP, List.of(required(SERVICE), optional(SERVICE)), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> DependencyRules.keepDomainIndependent(APP, List.of(required(DOMAIN)), List.of(), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> DependencyRules.keepDomainIndependent(APP, List.of(required(DOMAIN)), List.of(),
                        List.of("example...framework")));
        assertThrows(IllegalArgumentException.class,
                () -> DependencyRules.keepDomainIndependent(APP, List.of(required(DOMAIN)), List.of(),
                        List.of("example.framework..", "example.framework..")));
        assertEquals(SERVICE, required(SERVICE).pattern());
        assertFalse(optional(SERVICE).isRequired());
    }

    @Test
    void domainRuleAllowsOrdinaryJavaDependenciesAndAbsentFrameworks() {
        var scope = importOnly(Order.class, OrderService.class, StockLedger.class);
        assertTrue(nativeDependencyRule(DOMAIN, "java.time").evaluate(scope).hasViolation());
        domainRule().check(scope);
    }

    @Test
    void domainRuleMatchesDirectInternalApplicationAndInfrastructureEdges() {
        var scope = importOnly(Order.CallsApplication.class, Order.CallsStorage.class, OrderService.class, StockLedger.class);
        var expected = new ArrayList<>(details(nativeDependencyRule(DOMAIN, SERVICE), scope));
        expected.addAll(details(nativeDependencyRule(DOMAIN, STORAGE), scope));
        expected.sort(String::compareTo);
        assertEquals(2, expected.size());
        assertEquals(expected, details(domainRule(), scope));
    }

    @Test
    void bansExternalFrameworkAnnotationsWithoutRequiringTheirClassInTheImport() {
        var scope = importOnly(Order.Annotated.class, OrderService.class, StockLedger.class);
        assertFalse(scope.contain(FrameworkModel.class));
        singleViolation(domainRule(), scope, "is annotated with", FrameworkModel.class.getName());
        DependencyRules.keepDomainIndependent(APP, List.of(required(DOMAIN)), List.of(optional(STORAGE)), List.of())
                .check(scope);
    }

    @Test
    void domainRuleSeparatesOptionalRestrictionsAndReportsMissingInternalEndpoints() {
        ArchRule rule = domainRule();
        var partial = details(rule, importOnly(Order.class));
        assertEquals(2, partial.size(), partial::toString);
        assertTrue(partial.stream().allMatch(line -> line.contains("Missing forbidden internal package")), partial::toString);
        assertTrue(partial.stream().anyMatch(line -> line.contains(SERVICE)), partial::toString);
        assertTrue(partial.stream().anyMatch(line -> line.contains(STORAGE)), partial::toString);
        var empty = details(rule, importOnly());
        assertEquals(4, empty.size(), empty::toString);
        assertTrue(empty.stream().allMatch(line -> line.contains("0 eligible classes")), empty::toString);
        var externalOnly = DependencyRules.keepDomainIndependent(APP, List.of(required(DOMAIN)), List.of(),
                List.of("jakarta.persistence.."));
        singleViolation(externalOnly, importOnly(OrderService.class), "Missing domain package", DOMAIN);
        externalOnly.check(importOnly(Order.class));

        // A broad selector in the external list has no effect on a target in the application.
        DependencyRules.keepDomainIndependent(APP, List.of(required(DOMAIN)), List.of(optional(SHOP + ".missing..")),
                List.of(SERVICE)).check(importOnly(Order.CallsApplication.class));
    }

    private static ArchRule domainRule() {
        return DependencyRules.keepDomainIndependent(APP, List.of(required(DOMAIN)),
                List.of(required(SERVICE), required(STORAGE)), List.of(FrameworkModel.class.getPackageName() + ".."));
    }
}
