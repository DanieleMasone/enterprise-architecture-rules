package io.github.danielemasone.archrules;

import static io.github.danielemasone.archrules.NativeArchUnitBaselineTest.importOnly;
import static io.github.danielemasone.archrules.PackageSelector.optional;
import static io.github.danielemasone.archrules.PackageSelector.required;
import static io.github.danielemasone.archrules.PolicyTestSupport.API;
import static io.github.danielemasone.archrules.PolicyTestSupport.APP;
import static io.github.danielemasone.archrules.PolicyTestSupport.CATALOG;
import static io.github.danielemasone.archrules.PolicyTestSupport.ORDERS;
import static io.github.danielemasone.archrules.PolicyTestSupport.SERVICE;
import static io.github.danielemasone.archrules.PolicyTestSupport.SHOP;
import static io.github.danielemasone.archrules.PolicyTestSupport.STORAGE;
import static io.github.danielemasone.archrules.PolicyTestSupport.details;
import static io.github.danielemasone.archrules.PolicyTestSupport.singleViolation;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.lang.ArchRule;
import io.github.danielemasone.archrules.ModuleRules.Module;
import io.github.danielemasone.archrules.fixtures.framework.FrameworkModel;
import io.github.danielemasone.archrules.fixtures.shop.catalog.api.CatalogApi;
import io.github.danielemasone.archrules.fixtures.shop.catalog.storage.StockLedger;
import io.github.danielemasone.archrules.fixtures.shop.misc.Unassigned;
import io.github.danielemasone.archrules.fixtures.shop.ordering.domain.Order;
import io.github.danielemasone.archrules.fixtures.shop.ordering.service.OrderService;
import io.github.danielemasone.archrules.fixtures.shop.ordering.service.impl.OrderDelegate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.junit.jupiter.api.Test;

class ModuleRulesTest {

    static final Module ORDERING = new Module("ordering", List.of(required(ORDERS)),
            List.of(required(SERVICE + "..")), List.of("catalog"));
    static final Module INVENTORY = new Module("catalog", List.of(required(CATALOG), required(STORAGE)),
            List.of(required(API)), List.of());

    @Test
    void permitsAuthorizedCallsAcrossDifferentlyStructuredApisAndWithinOneModule() {
        standardModules().check(importOnly(OrderService.class, CatalogApi.class, StockLedger.class, Order.class));
    }

    @Test
    void acceptsAnotherClassInTheExactApiPackageButNotOneInASubpackage() {
        var client = new Module("client", List.of(required(Unassigned.class.getPackageName())),
                List.of(), List.of("ordering"));
        var ordering = new Module("ordering", ORDERING.packages(), List.of(required(SERVICE)), List.of());
        var rule = ModuleRules.enforce(SHOP + ".[misc|ordering]..", List.of(client, ordering));

        // The client references OrderService. Catalog is outside the selected application.
        rule.check(importOnly(Unassigned.CallsOrdering.class, OrderService.class, CatalogApi.class));
        var partial = importOnly(Unassigned.CallsOrdering.class, OrderService.UsesOwnPackage.class);
        assertFalse(partial.contain(OrderService.class));
        rule.check(partial);
        singleViolation(rule, importOnly(Unassigned.CallsOrdering.class, OrderDelegate.class),
                "Missing API of module 'ordering'", SERVICE);
    }

    @Test
    void modulePermissionsAreNotTransitive() {
        var catalog = new Module("catalog", INVENTORY.packages(), INVENTORY.apiPackages(), List.of("other"));
        var packages = List.of(required(Unassigned.class.getPackageName()));
        var other = new Module("other", packages, packages, List.of());
        var rule = ModuleRules.enforce(APP, List.of(ORDERING, catalog, other));

        var scope = importOnly(OrderService.class, OrderService.CallsUnassigned.class,
                CatalogApi.class, StockLedger.class, Unassigned.class);
        singleViolation(rule, scope, "ordering", "not allowed", "other", Unassigned.class.getName(), "calls method");
    }

    @Test
    void snapshotsModuleScopesApisAndPermissionsWhenDeclared() {
        var scopes = new ArrayList<>(ORDERING.packages());
        var api = new ArrayList<>(ORDERING.apiPackages());
        var permissions = new ArrayList<>(ORDERING.allowedModules());
        var module = new Module("ordering", scopes, api, permissions);
        var modules = new ArrayList<>(List.of(module, INVENTORY));
        var rule = ModuleRules.enforce(APP, modules);

        scopes.clear();
        api.clear();
        permissions.clear();
        modules.clear();

        rule.check(importOnly(OrderService.class, CatalogApi.class, StockLedger.class));
        assertEquals(ORDERING.apiPackages(), module.apiPackages());
        assertEquals(ORDERING.allowedModules(), module.allowedModules());
        assertThrows(UnsupportedOperationException.class, () -> module.allowedModules().clear());
    }

    @Test
    void rejectsAnApiCallWithoutPermission() {
        var closed = new Module("ordering", ORDERING.packages(), ORDERING.apiPackages(), List.of());
        var rule = ModuleRules.enforce(APP, List.of(closed, INVENTORY));
        singleViolation(rule, importOnly(OrderService.class, CatalogApi.class, StockLedger.class),
                "Module 'ordering' is not allowed to depend on module 'catalog'", "calls method",
                "(OrderService.java:");
    }

    @Test
    void rejectsInternalAccessDespitePermissionAndKeepsTheNativeDependencyObject() {
        var scope = importOnly(OrderService.CallsInternal.class, CatalogApi.class, StockLedger.class);
        ArchRule rule = standardModules();
        singleViolation(rule, scope, "internal package of module 'catalog'", "calls method", StockLedger.class.getName());

        var violations = new ArrayList<Dependency>();
        rule.evaluate(scope).handleViolations((Collection<Dependency> dependencies, String message) ->
                violations.addAll(dependencies));
        assertEquals(1, violations.size());
        assertEquals(StockLedger.class.getName(), violations.getFirst().getTargetClass().getName());
    }

    @Test
    void checksEveryRequiredScopeAndApiSelectorIndependentlyWithinTheOwner() {
        var rule = standardModules();
        var complete = importOnly(OrderService.class, CatalogApi.class, StockLedger.class, FrameworkModel.class);
        rule.check(complete);
        singleViolation(rule, importOnly(OrderService.class, CatalogApi.class), "Missing module 'catalog' package", STORAGE);
        singleViolation(rule, importOnly(OrderService.class, StockLedger.class), "Missing API of module 'catalog' package", API);
        rule.check(complete);

        var staleApi = new Module("catalog", INVENTORY.packages(), List.of(required(FrameworkModel.class.getPackageName())), List.of());
        singleViolation(ModuleRules.enforce(APP, List.of(ORDERING, staleApi)), complete,
                "Missing API of module 'catalog' package", FrameworkModel.class.getPackageName());
    }

    @Test
    void optionalModulesAlwaysEnforceVisibilityButRequireApiPresenceOnlyWhenImported() {
        var optionalModule = new Module("catalog", List.of(optional(CATALOG)), List.of(required(API)), List.of());
        var rule = ModuleRules.enforce(APP, List.of(ORDERING, optionalModule));
        rule.check(importOnly(OrderService.UsesOwnPackage.class));
        rule.check(importOnly(OrderService.class));
        var resolvedOnly = importOnly(OrderService.CallsInternal.class);
        assertFalse(resolvedOnly.contain(StockLedger.class));
        singleViolation(rule, resolvedOnly, "internal package of module 'catalog'", StockLedger.class.getName());
        singleViolation(rule, importOnly(OrderService.class, StockLedger.class), "Missing API of module 'catalog' package", API);
    }

    @Test
    void reportsUnclassifiedAndAmbiguousInternalTargetsAndImports() {
        var rule = standardModules();
        var partial = importOnly(OrderService.CallsUnassigned.class, CatalogApi.class, StockLedger.class);
        assertFalse(partial.contain(Unassigned.class));
        singleViolation(rule, partial, "matches no module", "calls method", Unassigned.class.getName());
        singleViolation(rule, importOnly(OrderService.class, CatalogApi.class, StockLedger.class, Unassigned.class),
                "Unclassified internal package", Unassigned.class.getPackageName());

        var overlapping = new Module("other", List.of(optional(SHOP + "..api..")), List.of(), List.of());
        var ambiguous = ModuleRules.enforce(APP, List.of(ORDERING, INVENTORY, overlapping));
        singleViolation(ambiguous, importOnly(OrderService.class, CatalogApi.class, StockLedger.class),
                "Ambiguous internal package", "[catalog, other]");

        var optionalCatalog = new Module("catalog", List.of(optional(CATALOG)), List.of(optional(API)), List.of());
        var resolved = ModuleRules.enforce(APP, List.of(ORDERING, optionalCatalog, overlapping));
        singleViolation(resolved, importOnly(OrderService.class), "Ambiguous internal package", "calls method", "[catalog, other]");
    }

    @Test
    void rejectsMisconfiguredPermissionsNamesAndOwnership() {
        var unknown = new Module("ordering", ORDERING.packages(), List.of(), List.of("missing"));
        assertThrows(IllegalArgumentException.class, () -> ModuleRules.enforce(APP, List.of(unknown, INVENTORY)));
        var withoutApi = new Module("catalog", INVENTORY.packages(), List.of(), List.of());
        assertThrows(IllegalArgumentException.class, () -> ModuleRules.enforce(APP, List.of(ORDERING, withoutApi)));
        var duplicateName = new Module("ordering", INVENTORY.packages(), List.of(), List.of());
        assertThrows(IllegalArgumentException.class, () -> ModuleRules.enforce(APP, List.of(ORDERING, duplicateName)));
        var duplicateSelector = new Module("duplicate", ORDERING.packages(), List.of(), List.of());
        assertThrows(IllegalArgumentException.class, () -> ModuleRules.enforce(APP, List.of(ORDERING, duplicateSelector)));
        assertThrows(IllegalArgumentException.class, () -> new Module("x", ORDERING.packages(), List.of(), List.of("x")));
        assertThrows(IllegalArgumentException.class,
                () -> new Module("x", ORDERING.packages(), List.of(), List.of("catalog", "catalog")));
    }

    @Test
    void reportsAllMissingRequiredModuleDeclarationsOnAnEmptyImport() {
        var result = details(standardModules().allowEmptyShould(true), importOnly());
        assertEquals(6, result.size(), result::toString);
        assertTrue(result.stream().allMatch(line -> line.contains("0 eligible classes")), result::toString);
    }

    private static ArchRule standardModules() {
        return ModuleRules.enforce(APP, List.of(ORDERING, INVENTORY));
    }
}
