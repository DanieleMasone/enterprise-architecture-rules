package example.verify;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import example.shop.catalog.api.CatalogApi;
import example.shop.catalog.store.Inventory;
import example.shop.ordering.model.Order;
import example.shop.ordering.usecase.OrderService;

@AnalyzeClasses(packages = "example.shop", importOptions = ImportOption.DoNotIncludeTests.class)
class AnnotatedPoliciesTest {

    @ArchTest
    static final ArchRule application = PackagedPolicies.APPLICATION;

    @ArchTest
    static void seesBothMavenArtifacts(JavaClasses classes) {
        assertTrue(classes.contain(CatalogApi.class));
        assertTrue(classes.contain(Inventory.class));
        assertTrue(classes.contain(Order.class));
        assertTrue(classes.contain(OrderService.class));
    }
}
