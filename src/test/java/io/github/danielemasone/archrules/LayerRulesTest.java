package io.github.danielemasone.archrules;

import static io.github.danielemasone.archrules.LayerRules.Mode.ALLOW_ONLY;
import static io.github.danielemasone.archrules.LayerRules.Mode.FORBID_LIST;
import static io.github.danielemasone.archrules.NativeArchUnitBaselineTest.importOnly;
import static io.github.danielemasone.archrules.PackageSelector.optional;
import static io.github.danielemasone.archrules.PackageSelector.required;
import static io.github.danielemasone.archrules.PolicyTestSupport.API;
import static io.github.danielemasone.archrules.PolicyTestSupport.APP;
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
import com.tngtech.archunit.library.Architectures;
import io.github.danielemasone.archrules.LayerRules.Direction;
import io.github.danielemasone.archrules.LayerRules.Layer;
import io.github.danielemasone.archrules.fixtures.framework.FrameworkModel;
import io.github.danielemasone.archrules.fixtures.shop.catalog.api.CatalogApi;
import io.github.danielemasone.archrules.fixtures.shop.catalog.storage.StockLedger;
import io.github.danielemasone.archrules.fixtures.shop.misc.Unassigned;
import io.github.danielemasone.archrules.fixtures.shop.ordering.domain.Order;
import io.github.danielemasone.archrules.fixtures.shop.ordering.service.OrderService;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class LayerRulesTest {

    private static final Layer USE_CASES = new Layer("use cases", List.of(required(SERVICE), required(API)));
    private static final Layer MODEL = new Layer("model", List.of(required(DOMAIN)));
    private static final Layer STORAGE_ADAPTER = new Layer("storage", List.of(required(STORAGE)));
    private static final Layer OPTIONAL_INTEGRATION = new Layer("optional integration", List.of(optional(SHOP + ".bridge..")));
    private static final List<Layer> STANDARD_LAYERS = List.of(USE_CASES, MODEL, STORAGE_ADAPTER, OPTIONAL_INTEGRATION);

    @Test
    void allowsSameLayerAcrossPackagesAuthorizedDirectionsAndExternalDependencies() {
        strictLayers().check(importOnly(OrderService.class, CatalogApi.class, StockLedger.class,
                Order.Annotated.class, FrameworkModel.class));
    }

    @Test
    void detectsTheSameForbiddenLayerDirectionAsArchUnit() {
        ArchRule nativeLayers = Architectures.layeredArchitecture().consideringOnlyDependenciesInAnyPackage(APP)
                .layer("use cases").definedBy(SERVICE, API)
                .layer("model").definedBy(DOMAIN)
                .layer("storage").definedBy(STORAGE)
                .whereLayer("use cases").mayOnlyAccessLayers("storage")
                .whereLayer("model").mayNotAccessAnyLayer();
        var scope = importOnly(Order.CallsApplication.class, OrderService.class, CatalogApi.class, StockLedger.class);
        singleViolation(strictLayers(), scope, OrderService.class.getName(), "has type", "(Order.java:");
        assertEquals(details(nativeLayers, scope), details(strictLayers(), scope));
    }

    @Test
    void forbiddenDirectionsAreDirectionalAndAnEmptyDenyListIsOpen() {
        var scope = importOnly(Order.CallsApplication.class, OrderService.class, CatalogApi.class, StockLedger.class);
        var reverseOnly = LayerRules.enforce(APP, STANDARD_LAYERS, FORBID_LIST, List.of(new Direction("use cases", "model")));
        reverseOnly.check(scope);
        var deny = LayerRules.enforce(APP, STANDARD_LAYERS, FORBID_LIST, List.of(new Direction("model", "use cases")));
        singleViolation(deny, scope, OrderService.class.getName());
        LayerRules.enforce(APP, STANDARD_LAYERS, FORBID_LIST, List.of()).check(scope);

        var closed = LayerRules.enforce(APP, STANDARD_LAYERS, ALLOW_ONLY, List.of());
        singleViolation(closed, importOnly(Order.class, OrderService.class, CatalogApi.class, StockLedger.class),
                StockLedger.class.getName(), "calls method");
    }

    @Test
    void requiresEachSelectorAcrossRepeatedEvaluationsAndRespectsOptionalLayers() {
        var layers = new ArrayList<>(STANDARD_LAYERS);
        var rule = LayerRules.enforce(APP, layers, ALLOW_ONLY, List.of(new Direction("use cases", "storage")));
        layers.clear();
        var full = importOnly(Order.class, OrderService.class, CatalogApi.class, StockLedger.class);
        rule.check(full);
        singleViolation(rule, importOnly(Order.class, OrderService.class, StockLedger.class),
                "Missing layer 'use cases' package", API);
        var empty = details(rule.allowEmptyShould(true), importOnly());
        assertEquals(5, empty.size(), empty::toString);
        assertFalse(empty.stream().anyMatch(line -> line.contains("optional integration")), empty::toString);
        rule.check(full);
    }

    @Test
    void refusesUnclassifiedImportedPackagesEvenWhenNoDirectionsAreForbidden() {
        var rule = LayerRules.enforce(APP, STANDARD_LAYERS, FORBID_LIST, List.of());
        singleViolation(rule, importOnly(Order.class, OrderService.class, CatalogApi.class, StockLedger.class, Unassigned.class),
                "Unclassified internal package", Unassigned.class.getPackageName(), "matches no layer");
    }

    @Test
    void diagnosesUnclassifiedResolvedTargetsWithNativeSourceLocations() {
        var scope = importOnly(Order.class, OrderService.CallsUnassigned.class, CatalogApi.class, StockLedger.class);
        assertFalse(scope.contain(Unassigned.class));
        singleViolation(strictLayers(), scope, "Unclassified internal package", "calls method",
                Unassigned.class.getName(), "(OrderService.java:");
    }

    @Test
    void appliesLayerDirectionsToClassifiedTargetsResolvedOutsideTheExplicitImport() {
        var service = new Layer("use cases", List.of(required(SERVICE)));
        var catalog = new Layer("catalog", List.of(optional(API)));
        var scope = importOnly(OrderService.class);
        assertFalse(scope.contain(CatalogApi.class));
        LayerRules.enforce(APP, List.of(service, catalog), ALLOW_ONLY, List.of(new Direction("use cases", "catalog")))
                .check(scope);
        singleViolation(LayerRules.enforce(APP, List.of(service, catalog), ALLOW_ONLY, List.of()),
                scope, CatalogApi.class.getName() + ".reserve", "(OrderService.java:");
    }

    @Test
    void identifiesRealPackageOverlapAndIgnoresOverlapOutsideTheApplication() {
        var overlap = LayerRules.enforce(APP, List.of(new Layer("everything", List.of(required(APP))), MODEL),
                FORBID_LIST, List.of());
        singleViolation(overlap, importOnly(Order.class), "Ambiguous internal package", "[everything, model]");

        String framework = FrameworkModel.class.getPackageName();
        var unrelated = LayerRules.enforce(APP, List.of(
                new Layer("everything", List.of(required(APP), optional(framework))),
                new Layer("outside", List.of(optional(framework + "..")))), FORBID_LIST, List.of());
        unrelated.check(importOnly(Order.class, FrameworkModel.class));
    }

    @Test
    void rejectsDuplicateNamesDuplicatePatternsAndInvalidDirections() {
        assertThrows(IllegalArgumentException.class, () -> new Layer(" ", List.of(required(APP))));
        assertThrows(IllegalArgumentException.class, () -> new Layer("empty", List.of()));
        var duplicateName = new Layer("model", List.of(required(SERVICE)));
        var duplicateSelector = new Layer("duplicate", List.of(optional(DOMAIN)));
        assertThrows(IllegalArgumentException.class,
                () -> LayerRules.enforce(APP, List.of(MODEL, duplicateName), ALLOW_ONLY, List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> LayerRules.enforce(APP, List.of(MODEL, duplicateSelector), ALLOW_ONLY, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new Direction("model", "model"));
        assertThrows(IllegalArgumentException.class,
                () -> LayerRules.enforce(APP, STANDARD_LAYERS, ALLOW_ONLY, List.of(new Direction("model", "missing"))));
        assertThrows(IllegalArgumentException.class,
                () -> LayerRules.enforce(APP, STANDARD_LAYERS, null, List.of()));
        var repeated = new Direction("use cases", "storage");
        assertThrows(IllegalArgumentException.class,
                () -> LayerRules.enforce(APP, STANDARD_LAYERS, FORBID_LIST, List.of(repeated, repeated)));
    }

    private static ArchRule strictLayers() {
        return LayerRules.enforce(APP, STANDARD_LAYERS, ALLOW_ONLY, List.of(new Direction("use cases", "storage")));
    }
}
