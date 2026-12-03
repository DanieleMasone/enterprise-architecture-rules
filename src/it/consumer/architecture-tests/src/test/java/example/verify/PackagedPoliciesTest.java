package example.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import example.framework.LegacyModel;
import example.shop.catalog.api.CatalogApi;
import example.shop.catalog.store.Inventory;
import example.shop.ordering.model.FrameworkOrder;
import example.shop.ordering.model.Order;
import example.shop.ordering.usecase.BypassesCatalogApi;
import example.shop.ordering.usecase.OrderService;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class PackagedPoliciesTest {

    @Test
    void checksTheComposedPoliciesOnBothMavenModules() {
        var scope = importApplication();
        assertNotEquals(OrderService.class.getProtectionDomain().getCodeSource().getLocation(),
                CatalogApi.class.getProtectionDomain().getCodeSource().getLocation(),
                "The ordering and catalog bytecode must come from distinct Maven artifacts");
        PackagedPolicies.APPLICATION.check(scope);
        assertFalse(PackagedPolicies.APPLICATION.evaluate(scope).hasViolation());
    }

    @Test
    void detectsTheSameCompiledApiBypassAsLayerAndModuleViolations() {
        var scope = importApplication(BypassesCatalogApi.class);
        assertOnlyFinding(PackagedPolicies.LAYERS, scope, "BypassesCatalogApi.reserveWithoutApi", "Inventory.reserve");
        assertOnlyFinding(PackagedPolicies.BOUNDARIES, scope, "internal package of module 'catalog'", "Inventory.reserve");

        var combined = PackagedPolicies.APPLICATION.evaluate(scope).getFailureReport().getDetails();
        assertEquals(2, combined.size(), combined::toString);
    }

    @Test
    void detectsAForbiddenFrameworkAnnotationWithoutImportingTheFramework() {
        var scope = importApplication(FrameworkOrder.class);
        assertFalse(scope.contain(LegacyModel.class));
        assertOnlyFinding(PackagedPolicies.DOMAIN, scope, "FrameworkOrder", "is annotated with", "example.framework.LegacyModel");

        var failure = assertThrows(AssertionError.class, () -> PackagedPolicies.APPLICATION.check(scope));
        assertTrue(failure.getMessage().contains("govern ordering and catalog"), failure::getMessage);
        assertTrue(failure.getMessage().contains("example.framework.LegacyModel"), failure::getMessage);
    }

    private static JavaClasses importApplication(Class<?>... extras) {
        List<Class<?>> types = new ArrayList<>(List.of(OrderService.class, Order.class, CatalogApi.class, Inventory.class));
        types.addAll(List.of(extras));
        var scope = new ClassFileImporter().importClasses(types);
        assertEquals(types.size(), scope.size());
        for (Class<?> type : types) {
            assertTrue(scope.contain(type), type::getName);
        }
        return scope;
    }

    private static void assertOnlyFinding(ArchRule rule, JavaClasses scope, String... fragments) {
        var findings = rule.evaluate(scope).getFailureReport().getDetails();
        assertEquals(1, findings.size(), findings::toString);
        for (String fragment : fragments) {
            assertTrue(findings.getFirst().contains(fragment), findings::toString);
        }
    }
}
