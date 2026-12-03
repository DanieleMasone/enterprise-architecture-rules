package io.github.danielemasone.archrules;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.CompositeArchRule;
import io.github.danielemasone.archrules.fixtures.origin.AllowedOrigin;
import io.github.danielemasone.archrules.fixtures.origin.DependencyOrigin;
import io.github.danielemasone.archrules.fixtures.target.BoundaryTarget;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class NativeArchUnitBaselineTest {

    static final String ORIGIN_PACKAGE = AllowedOrigin.class.getPackageName();
    static final String TARGET_PACKAGE = BoundaryTarget.class.getPackageName();
    private static final String MISSING_ORIGIN = ORIGIN_PACKAGE + ".removed";
    private static final String MISSING_TARGET = TARGET_PACKAGE + ".removed";

    private enum NativeOutcome {
        PASS, VIOLATION, EMPTY_SELECTION_ERROR
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("scenarios")
    void nativeRuleUsesDefaultEmptySelectionBehavior(
            String scenario, String origin, String target, JavaClasses scope,
            NativeOutcome nativeOutcome, boolean guardedViolation) {
        ArchRule rule = nativeDependencyRule(origin, target);
        if (nativeOutcome == NativeOutcome.EMPTY_SELECTION_ERROR) {
            AssertionError error = assertThrows(AssertionError.class, () -> rule.evaluate(scope));
            assertTrue(error.getMessage().contains("failed to check any classes"), error::getMessage);
        } else {
            var result = rule.evaluate(scope);
            assertEquals(nativeOutcome == NativeOutcome.VIOLATION, result.hasViolation(),
                    result.getFailureReport()::toString);
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("scenarios")
    void nativePresenceChecksCloseTheDestinationGap(
            String scenario, String origin, String target, JavaClasses scope,
            NativeOutcome nativeOutcome, boolean guardedViolation) {
        var result = guardedNativeRule(origin, target).evaluate(scope);
        assertEquals(guardedViolation, result.hasViolation(), result.getFailureReport()::toString);
    }

    @Test
    void nativeCountConditionRetainsMatchesAcrossEvaluationsInArchUnit151() {
        JavaClasses complete = importOnly(AllowedOrigin.class, BoundaryTarget.class);
        JavaClasses partial = importOnly(AllowedOrigin.class);
        ArchRule guarded = guardedNativeRule(ORIGIN_PACKAGE, TARGET_PACKAGE);

        assertTrue(guardedNativeRule(ORIGIN_PACKAGE, TARGET_PACKAGE).evaluate(partial).hasViolation());
        assertFalse(guarded.evaluate(complete).hasViolation());
        assertFalse(guarded.evaluate(partial).hasViolation());
    }

    static Stream<Arguments> scenarios() {
        return Stream.of(
                Arguments.of("both endpoints with no forbidden edge", ORIGIN_PACKAGE, TARGET_PACKAGE,
                        importOnly(AllowedOrigin.class, BoundaryTarget.class), NativeOutcome.PASS, false),
                Arguments.of("both endpoints with a forbidden edge", ORIGIN_PACKAGE, TARGET_PACKAGE,
                        importOnly(DependencyOrigin.class, BoundaryTarget.class), NativeOutcome.VIOLATION, true),
                Arguments.of("missing origin", MISSING_ORIGIN, TARGET_PACKAGE,
                        importOnly(AllowedOrigin.class, BoundaryTarget.class), NativeOutcome.EMPTY_SELECTION_ERROR, true),
                Arguments.of("missing destination", ORIGIN_PACKAGE, MISSING_TARGET,
                        importOnly(AllowedOrigin.class, BoundaryTarget.class), NativeOutcome.PASS, true),
                Arguments.of("nonempty import missing both endpoints", MISSING_ORIGIN, MISSING_TARGET,
                        importOnly(AllowedOrigin.class), NativeOutcome.EMPTY_SELECTION_ERROR, true),
                Arguments.of("completely empty import", ORIGIN_PACKAGE, TARGET_PACKAGE,
                        importOnly(), NativeOutcome.EMPTY_SELECTION_ERROR, true));
    }

    static JavaClasses importOnly(Class<?>... types) {
        JavaClasses scope = new ClassFileImporter().importClasses(types);
        assertEquals(types.length, scope.size());
        for (Class<?> type : types) {
            assertTrue(scope.contain(type), type::getName);
        }
        return scope;
    }

    static ArchRule nativeDependencyRule(String origin, String target) {
        return noClasses().that().resideInAPackage(origin)
                .should().dependOnClassesThat().resideInAPackage(target);
    }

    static ArchRule guardedNativeRule(String origin, String target) {
        return CompositeArchRule.of(requirePresence("origin", origin))
                .and(requirePresence("target", target))
                .and(nativeDependencyRule(origin, target).allowEmptyShould(true));
    }

    private static ArchRule requirePresence(String endpoint, String selector) {
        return classes().that().resideInAPackage(selector)
                .should().containNumberOfElements(DescribedPredicate.describe("be positive", count -> count > 0))
                .as(endpoint + " package '" + selector + "' must be present")
                .allowEmptyShould(true);
    }
}
