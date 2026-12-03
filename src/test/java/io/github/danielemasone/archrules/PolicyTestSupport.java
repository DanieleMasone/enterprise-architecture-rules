package io.github.danielemasone.archrules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.lang.ArchRule;
import io.github.danielemasone.archrules.fixtures.shop.ordering.service.OrderService;
import java.util.List;

final class PolicyTestSupport {

    static final String SHOP = OrderService.class.getPackageName().replace(".ordering.service", "");
    static final String APP = SHOP + "..";
    static final String ORDERS = SHOP + ".ordering..";
    static final String SERVICE = SHOP + ".ordering.service";
    static final String DOMAIN = SHOP + ".ordering.domain..";
    static final String CATALOG = SHOP + ".catalog..";
    static final String API = SHOP + ".catalog.api..";
    static final String STORAGE = SHOP + ".catalog.storage..";

    private PolicyTestSupport() {
    }

    static List<String> details(ArchRule rule, JavaClasses classes) {
        return rule.evaluate(classes).getFailureReport().getDetails();
    }

    static void singleViolation(ArchRule rule, JavaClasses classes, String... fragments) {
        List<String> details = details(rule, classes);
        assertEquals(1, details.size(), details::toString);
        for (String fragment : fragments) {
            assertTrue(details.getFirst().contains(fragment), details::toString);
        }
    }
}
