package io.github.danielemasone.archrules;

import static io.github.danielemasone.archrules.NativeArchUnitBaselineTest.importOnly;
import static io.github.danielemasone.archrules.PackageSelector.optional;
import static io.github.danielemasone.archrules.PackageSelector.required;
import static io.github.danielemasone.archrules.PolicyTestSupport.APP;
import static io.github.danielemasone.archrules.PolicyTestSupport.CATALOG;
import static io.github.danielemasone.archrules.PolicyTestSupport.SHOP;
import static io.github.danielemasone.archrules.PolicyTestSupport.details;
import static io.github.danielemasone.archrules.PolicyTestSupport.singleViolation;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tngtech.archunit.ArchConfiguration;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.CompositeArchRule;
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition;
import io.github.danielemasone.archrules.ModuleRules.Module;
import io.github.danielemasone.archrules.fixtures.framework.FrameworkModel;
import io.github.danielemasone.archrules.fixtures.shop.catalog.api.CatalogApi;
import io.github.danielemasone.archrules.fixtures.shop.catalog.storage.StockLedger;
import io.github.danielemasone.archrules.fixtures.shop.misc.Unassigned;
import io.github.danielemasone.archrules.fixtures.shop.ordering.domain.Order;
import io.github.danielemasone.archrules.fixtures.shop.ordering.service.OrderService;
import java.util.List;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CycleRulesTest {

    private static final String TOP_LEVEL_CAPTURE = SHOP + ".(*)..";

    @Test
    void reportsTheSameCycleAndNativeDependencyEvidenceAsArchUnit() {
        var cyclic = importOnly(OrderService.class, CatalogApi.class, CatalogApi.CallsOrders.class, StockLedger.class);
        ArchRule library = CycleRules.noPackageCycles(APP, TOP_LEVEL_CAPTURE);
        ArchRule nativeCycles = SlicesRuleDefinition.slices().matching(TOP_LEVEL_CAPTURE).should().beFreeOfCycles();
        singleViolation(library, cyclic, "Cycle detected", OrderService.class.getName(), CatalogApi.CallsOrders.class.getName(),
                "calls method", "has type");
        assertEquals(details(nativeCycles, cyclic), details(library, cyclic));
    }

    @Test
    void preservesTheNativeReportWhenCycleDetectionReachesItsLimit() {
        var scope = importOnly(OrderService.class, OrderService.CallsUnassigned.class, CatalogApi.class,
                CatalogApi.CallsOrders.class, Unassigned.class, Unassigned.CallsOrdering.class);
        ArchRule library = CycleRules.noPackageCycles(APP, TOP_LEVEL_CAPTURE).as("protect the shop");
        ArchRule nativeRule = SlicesRuleDefinition.slices().matching(TOP_LEVEL_CAPTURE)
                .should().beFreeOfCycles().as("protect the shop");
        var allNativeCycles = details(nativeRule, scope);
        assertEquals(2, allNativeCycles.size());
        assertEquals(allNativeCycles, details(library, scope));

        ArchConfiguration.withThreadLocalScope(configuration -> {
            configuration.setProperty("cycles.maxNumberToDetect", "1");
            var nativeResult = nativeRule.evaluate(scope).getFailureReport();
            var report = library.evaluate(scope).getFailureReport();
            String nativeHeader = nativeResult.toString().lines().findFirst().orElseThrow();
            assertTrue(nativeHeader.contains("maximum number of cycles to detect has been reached"));
            assertEquals(nativeHeader, report.toString().lines().findFirst().orElseThrow());
            assertEquals(1, report.getDetails().size());
            assertTrue(allNativeCycles.contains(report.getDetails().getFirst()));
            assertTrue(CompositeArchRule.of(library).evaluate(scope).hasViolation());
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "invalid"})
    void rejectsACycleLimitThatCouldPreventReporting(String limit) {
        var scope = importOnly(OrderService.class, CatalogApi.class, CatalogApi.CallsOrders.class, StockLedger.class);
        ArchRule library = CycleRules.noPackageCycles(APP, TOP_LEVEL_CAPTURE);

        ArchConfiguration.withThreadLocalScope(configuration -> {
            configuration.setProperty("cycles.maxNumberToDetect", limit);
            if ("0".equals(limit)) {
                var nativeCycles = SlicesRuleDefinition.slices().matching(TOP_LEVEL_CAPTURE).should().beFreeOfCycles();
                assertFalse(nativeCycles.evaluate(scope).hasViolation(), "Native ArchUnit can suppress all cycles at zero");
            }
            singleViolation(library, scope, "cycles.maxNumberToDetect", "positive integer");
            singleViolation(CycleRules.noModuleCycles(APP, List.of(ModuleRulesTest.ORDERING, ModuleRulesTest.INVENTORY)),
                    scope, "cycles.maxNumberToDetect", "positive integer");
        });
        singleViolation(library, scope, "Cycle detected");
    }

    @Test
    void groupsByAllCapturesAndIgnoresNonmatchingPackagesAndExternalClasses() {
        var rule = CycleRules.noPackageCycles(APP, SHOP + ".(*).(*)..");
        var cyclic = importOnly(OrderService.class, CatalogApi.class, CatalogApi.CallsOrders.class, Unassigned.class, FrameworkModel.class);
        singleViolation(rule, cyclic, "ordering - service", "catalog - api");
        var scoped = CycleRules.noPackageCycles(CATALOG, TOP_LEVEL_CAPTURE);
        scoped.check(cyclic);
    }

    @Test
    void preservesImportExclusionsAndReevaluatesTheSameRuleOnDifferentImports() {
        ArchRule rule = CycleRules.noPackageCycles(APP, TOP_LEVEL_CAPTURE).allowEmptyShould(false);
        var cyclic = importOnly(OrderService.class, CatalogApi.class, CatalogApi.CallsOrders.class);
        var filtered = new ClassFileImporter().withImportOption(location -> !location.contains("CatalogApi$CallsOrders.class"))
                .importClasses(OrderService.class, CatalogApi.class, CatalogApi.CallsOrders.class);
        assertTrue(filtered.contain(OrderService.class));
        assertTrue(filtered.contain(CatalogApi.class));
        assertFalse(filtered.contain(CatalogApi.CallsOrders.class));
        rule.check(filtered);
        singleViolation(rule, cyclic, "Cycle detected");
        rule.check(filtered);
        var reordered = importOnly(CatalogApi.CallsOrders.class, CatalogApi.class, OrderService.class);
        assertEquals(details(rule, cyclic), details(rule, reordered));
    }

    @Test
    void checksThatBothTheApplicationAndGroupingHaveEligibleParticipants() {
        var rule = CycleRules.noPackageCycles(APP, SHOP + ".absent.(*)..");
        singleViolation(rule, importOnly(Order.class), "Missing cycle grouping package", "absent");
        var result = details(rule.allowEmptyShould(true), importOnly());
        assertEquals(2, result.size(), result::toString);
        assertTrue(result.stream().anyMatch(line -> line.contains("Missing application package")), result::toString);
        assertThrows(IllegalArgumentException.class, () -> CycleRules.noPackageCycles(APP, SHOP + ".."));
        assertThrows(IllegalArgumentException.class, () -> CycleRules.noPackageCycles(APP, "example.**"));
    }

    @Test
    void checksCyclesBetweenExplicitHeterogeneousModuleScopesAndComposesWithPermissions() {
        var ordering = ModuleRulesTest.ORDERING;
        var catalog = ModuleRulesTest.INVENTORY;
        var modules = List.of(ordering, catalog);
        var boundary = ModuleRules.enforce(APP, modules);
        var cycles = CycleRules.noModuleCycles(APP, modules).as("protect module topology").because("modules are independently owned");
        var composite = CompositeArchRule.of(boundary).and(cycles);
        composite.check(importOnly(OrderService.class, CatalogApi.class, StockLedger.class, FrameworkModel.class));
        var cyclic = importOnly(OrderService.class, CatalogApi.class, CatalogApi.CallsOrders.class, StockLedger.class);
        singleViolation(cycles, cyclic, "Cycle detected", "catalog", "ordering");
        assertTrue(cycles.getDescription().contains("protect module topology, because modules are independently owned"));
        var result = details(composite, cyclic);
        assertEquals(2, result.size(), result::toString);
        assertTrue(result.stream().anyMatch(line -> line.contains("not allowed to depend on module 'ordering'")), result::toString);
        assertTrue(result.stream().anyMatch(line -> line.contains("Cycle detected")), result::toString);
    }

    @Test
    void explicitModuleCyclesRequireUnambiguousMembershipButDoNotCheckApiConfiguration() {
        var example = new Module("catalog", List.of(required(CATALOG)), List.of(required(SHOP + ".catalog.api.removed..")), List.of());
        var modules = List.of(ModuleRulesTest.ORDERING, example);
        var rule = CycleRules.noModuleCycles(APP, modules);
        rule.check(importOnly(OrderService.class, CatalogApi.class));
        singleViolation(rule, importOnly(OrderService.class), "Missing module 'catalog' package");
        singleViolation(rule, importOnly(OrderService.class, CatalogApi.class, Unassigned.class),
                "Unclassified internal package");
        var overlapping = new Module("overlap", List.of(optional(SHOP + "..api..")), List.of(), List.of());
        singleViolation(CycleRules.noModuleCycles(APP, List.of(ModuleRulesTest.ORDERING, example, overlapping)),
                importOnly(OrderService.class, CatalogApi.class), "Ambiguous internal package");
    }

    @Test
    void independentEvaluationsOfTheSameCycleRuleCanRunConcurrently() throws Exception {
        var rule = CycleRules.noPackageCycles(APP, TOP_LEVEL_CAPTURE);
        var cyclic = importOnly(OrderService.class, CatalogApi.class, CatalogApi.CallsOrders.class);
        var acyclic = importOnly(OrderService.class, CatalogApi.class);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var broken = workers.submit(() -> rule.evaluate(cyclic).hasViolation());
            var valid = workers.submit(() -> rule.evaluate(acyclic).hasViolation());
            assertTrue(broken.get());
            assertFalse(valid.get());
        }
    }
}
