package io.github.danielemasone.archrules;

import static io.github.danielemasone.archrules.NativeArchUnitBaselineTest.ORIGIN_PACKAGE;
import static io.github.danielemasone.archrules.NativeArchUnitBaselineTest.TARGET_PACKAGE;
import static io.github.danielemasone.archrules.NativeArchUnitBaselineTest.guardedNativeRule;
import static io.github.danielemasone.archrules.NativeArchUnitBaselineTest.importOnly;
import static io.github.danielemasone.archrules.NativeArchUnitBaselineTest.nativeDependencyRule;
import static io.github.danielemasone.archrules.PackageBoundaries.forbidInternalDependencies;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tngtech.archunit.ArchConfiguration;
import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.CompositeArchRule;
import com.tngtech.archunit.lang.EvaluationResult;
import io.github.danielemasone.archrules.fixtures.bridge.Bridge;
import io.github.danielemasone.archrules.fixtures.generated.GeneratedOrigin;
import io.github.danielemasone.archrules.fixtures.origin.AllowedOrigin;
import io.github.danielemasone.archrules.fixtures.origin.DependencyOrigin;
import io.github.danielemasone.archrules.fixtures.origin.nested.NestedOrigin;
import io.github.danielemasone.archrules.fixtures.originother.SiblingOrigin;
import io.github.danielemasone.archrules.fixtures.packageannotation.PackageAnnotationOrigin;
import io.github.danielemasone.archrules.fixtures.target.BoundaryTarget;
import io.github.danielemasone.archrules.fixtures.target.TargetWitness;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class PackageBoundariesTest {

    private static final String FIXTURES = PackageBoundaries.class.getPackageName() + ".fixtures";

    @Test
    void acceptsPresentPackagesWithoutAForbiddenEdge() {
        boundary().check(importOnly(AllowedOrigin.class, BoundaryTarget.class));
    }

    @Test
    void allowsReferencesOutsideTheTargetAndTransitivePaths() {
        JavaClasses scope = importOnly(DependencyOrigin.ThroughBridge.class, Bridge.class, BoundaryTarget.class);

        assertTrue(nativeDependencyRule(ORIGIN_PACKAGE, Bridge.class.getPackageName()).evaluate(scope).hasViolation());
        assertTrue(nativeDependencyRule(Bridge.class.getPackageName(), TARGET_PACKAGE).evaluate(scope).hasViolation());
        boundary().check(scope);
    }

    @ParameterizedTest
    @MethodSource("forbiddenDependencies")
    void reportsTheSameDirectDependenciesAsNativeArchUnit(
            Class<?> origin, Class<?> target, String dependencyDescription) {
        JavaClasses scope = importOnly(origin, target);

        List<String> expected = nativeDependencyRule(ORIGIN_PACKAGE, TARGET_PACKAGE)
                .evaluate(scope).getFailureReport().getDetails();
        EvaluationResult actual = boundary().evaluate(scope);

        assertTrue(actual.hasViolation());
        assertEquals(expected, actual.getFailureReport().getDetails());
        assertTrue(expected.stream().anyMatch(detail -> detail.contains(dependencyDescription)
                && detail.contains(origin.getName()) && detail.contains(target.getName())), expected::toString);
        List<Dependency> handled = new ArrayList<>();
        actual.handleViolations((Collection<Dependency> dependencies, String message) -> handled.addAll(dependencies));
        assertTrue(handled.stream().anyMatch(dependency -> dependency.getOriginClass().getName().equals(origin.getName())
                && dependency.getTargetClass().getName().equals(target.getName())), handled::toString);
    }

    static Stream<Arguments> forbiddenDependencies() {
        return Stream.of(
                Arguments.of(DependencyOrigin.class, BoundaryTarget.class, "has type"),
                Arguments.of(DependencyOrigin.Signature.class, BoundaryTarget.class, "has parameter"),
                Arguments.of(DependencyOrigin.Call.class, BoundaryTarget.class, "calls method"),
                Arguments.of(DependencyOrigin.Inheritance.class, BoundaryTarget.class, "extends class"),
                Arguments.of(DependencyOrigin.Implementation.class, BoundaryTarget.Contract.class, "implements interface"),
                Arguments.of(DependencyOrigin.Annotation.class, BoundaryTarget.Marker.class, "is annotated with"));
    }

    @Test
    void checkReportsThePolicyAndNativeSourceLocation() {
        JavaClasses scope = importOnly(DependencyOrigin.Call.class, BoundaryTarget.class);

        AssertionError failure = assertThrows(AssertionError.class, () -> boundary().check(scope));

        assertTrue(failure.getMessage().contains("forbid direct dependencies from '" + ORIGIN_PACKAGE + "' to '"
                + TARGET_PACKAGE + "'"), failure::getMessage);
        assertTrue(failure.getMessage().matches("(?s).*\\(DependencyOrigin\\.java:[1-9][0-9]*\\).*"),
                failure::getMessage);
    }

    @Test
    void identifiesTheMissingOriginOrTargetWithinTheImportedScope() {
        JavaClasses scope = importOnly(AllowedOrigin.class, BoundaryTarget.class);
        String oldOrigin = ORIGIN_PACKAGE + ".old";
        String oldTarget = TARGET_PACKAGE + ".old";

        assertMissing(forbidInternalDependencies(oldOrigin, TARGET_PACKAGE).evaluate(scope),
                "origin", oldOrigin, 2);
        assertFalse(nativeDependencyRule(ORIGIN_PACKAGE, oldTarget).evaluate(scope).hasViolation());
        assertMissing(forbidInternalDependencies(ORIGIN_PACKAGE, oldTarget).evaluate(scope),
                "target", oldTarget, 2);
    }

    @Test
    void reportsBothMissingEndpointsInANonemptyImport() {
        JavaClasses scope = importOnly(Bridge.class);
        assertBothMissing(boundary().evaluate(scope), 1);
    }

    @Test
    void evaluatesACompletelyEmptyImportAsAnOrdinaryViolation() {
        JavaClasses scope = importOnly();
        ArchRule rule = boundary();

        assertBothMissing(rule.evaluate(scope), 0);
        assertThrows(AssertionError.class, () -> rule.check(scope));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" \t", "example...internal", "example.**", "example.[internal]"})
    void rejectsInvalidSelectorsAndIdentifiesTheArgument(String selector) {
        var origin = assertThrows(IllegalArgumentException.class,
                () -> forbidInternalDependencies(selector, TARGET_PACKAGE));
        var target = assertThrows(IllegalArgumentException.class,
                () -> forbidInternalDependencies(ORIGIN_PACKAGE, selector));

        assertTrue(origin.getMessage().contains("origin package selector"), origin::getMessage);
        assertTrue(target.getMessage().contains("target package selector"), target::getMessage);
        if (selector != null && !selector.isBlank()) {
            assertTrue(origin.getMessage().contains(selector), origin::getMessage);
            assertTrue(target.getMessage().contains(selector), target::getMessage);
        }
    }

    @Test
    void exactSelectorsExcludeNestedPackages() {
        JavaClasses scope = importOnly(AllowedOrigin.class, NestedOrigin.class, BoundaryTarget.class);

        boundary().check(scope);
        var nested = forbidInternalDependencies(ORIGIN_PACKAGE + "..", TARGET_PACKAGE).evaluate(scope);
        assertFindsClass(nested, NestedOrigin.class);
    }

    @Test
    void doubleDotMatchesTheNamedPackageAndExcludesSimilarSiblings() {
        JavaClasses scope = importOnly(AllowedOrigin.class, SiblingOrigin.class, BoundaryTarget.class);
        forbidInternalDependencies(ORIGIN_PACKAGE + "..", TARGET_PACKAGE).check(scope);
    }

    @Test
    void starUsesNativeSingleSegmentMatching() {
        ArchRule wildcard = forbidInternalDependencies(FIXTURES + ".origi*", TARGET_PACKAGE);

        wildcard.check(importOnly(AllowedOrigin.class, NestedOrigin.class, BoundaryTarget.class));
        assertFindsClass(wildcard.evaluate(importOnly(SiblingOrigin.class, BoundaryTarget.class)), SiblingOrigin.class);

        String suffixRequired = FIXTURES + ".origin*";
        assertMissing(forbidInternalDependencies(suffixRequired, TARGET_PACKAGE)
                        .evaluate(importOnly(AllowedOrigin.class, BoundaryTarget.class)),
                "origin", suffixRequired, 2);
    }

    @Test
    void supportsNativeAlternationsAndRequiresAMatchAcrossTheSelector() {
        ArchRule alternation = forbidInternalDependencies(FIXTURES + ".[origin|bridge]", TARGET_PACKAGE);

        alternation.check(importOnly(AllowedOrigin.class, BoundaryTarget.class));
        assertFindsClass(alternation.evaluate(importOnly(Bridge.class, BoundaryTarget.class)), Bridge.class);
    }

    @Test
    void packageMatchingIsCaseSensitive() {
        JavaClasses scope = importOnly(AllowedOrigin.class, BoundaryTarget.class);
        String wrongCase = TARGET_PACKAGE.toUpperCase(Locale.ROOT);
        assertMissing(forbidInternalDependencies(ORIGIN_PACKAGE, wrongCase).evaluate(scope), "target", wrongCase, 2);
    }

    @Test
    void overlappingSelectorsCanCountTheSameClassAndStillForbidMatchingEdges() {
        ArchRule overlapping = forbidInternalDependencies(ORIGIN_PACKAGE, ORIGIN_PACKAGE);

        overlapping.check(importOnly(AllowedOrigin.class));
        assertFindsClass(overlapping.evaluate(importOnly(DependencyOrigin.SamePackage.class, AllowedOrigin.class)),
                AllowedOrigin.class);
    }

    @Test
    void metadataDoesNotEstablishPackagePresence() {
        String metadataPackage = FIXTURES + ".metadata";
        JavaClasses scope = new ClassFileImporter().importPackages(ORIGIN_PACKAGE, metadataPackage);

        assertTrue(scope.contain(AllowedOrigin.class));
        assertTrue(scope.contain(metadataPackage + ".package-info"));
        assertFalse(guardedNativeRule(ORIGIN_PACKAGE, metadataPackage).evaluate(scope).hasViolation());
        assertMissing(forbidInternalDependencies(ORIGIN_PACKAGE, metadataPackage).evaluate(scope),
                "target", metadataPackage, scope.size() - 1);
        assertMissing(forbidInternalDependencies(metadataPackage, ORIGIN_PACKAGE).evaluate(scope),
                "origin", metadataPackage, scope.size() - 1);
    }

    @Test
    void reportsPackageAnnotationDependencyLikeNativeArchUnit() {
        String origin = PackageAnnotationOrigin.class.getPackageName();
        String descriptor = origin + ".package-info";
        JavaClasses scope = new ClassFileImporter().importPackages(origin, TARGET_PACKAGE);

        assertTrue(scope.contain(PackageAnnotationOrigin.class));
        assertTrue(scope.contain(descriptor));
        assertTrue(scope.contain(BoundaryTarget.Marker.class));
        List<String> expected = nativeDependencyRule(origin, TARGET_PACKAGE)
                .evaluate(scope).getFailureReport().getDetails();
        assertTrue(expected.stream().anyMatch(detail -> detail.contains(descriptor)
                && detail.contains("is annotated with") && detail.contains(BoundaryTarget.Marker.class.getName())),
                expected::toString);

        assertEquals(expected, forbidInternalDependencies(origin, TARGET_PACKAGE)
                        .evaluate(scope).getFailureReport().getDetails(),
                "The boundary rule should report the native package annotation dependency");
    }

    @Test
    void resolvedClassesCanSupplyDependencyEvidenceButDoNotEstablishPresence() {
        JavaClasses partial = importOnly(DependencyOrigin.class);
        JavaClasses withTargetWitness = importOnly(DependencyOrigin.class, TargetWitness.class);
        var resolved = partial.get(DependencyOrigin.class).getDirectDependenciesFromSelf().stream()
                .map(Dependency::getTargetClass)
                .filter(target -> target.getName().equals(BoundaryTarget.class.getName()))
                .findFirst().orElseThrow();
        assertEquals("touch", resolved.getMethod("touch").getName());
        assertFalse(withTargetWitness.contain(BoundaryTarget.class));

        assertMissing(boundary().evaluate(partial), "target", TARGET_PACKAGE, 1);
        assertFindsClass(boundary().evaluate(withTargetWitness), BoundaryTarget.class);
    }

    @Test
    void honorsTheConsumersTestClassExclusion() {
        String libraryPackage = PackageBoundaries.class.getPackageName();
        JavaClasses scope = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages(libraryPackage);

        assertTrue(scope.contain(PackageBoundaries.class));
        assertFalse(scope.contain(AllowedOrigin.class));
        assertMissing(forbidInternalDependencies(libraryPackage, ORIGIN_PACKAGE).evaluate(scope),
                "target", ORIGIN_PACKAGE, scope.size());
    }

    @Test
    void generatedClassesFollowTheImportersInclusionDecision() {
        String generatedPackage = GeneratedOrigin.class.getPackageName();
        ArchRule rule = forbidInternalDependencies(generatedPackage, TARGET_PACKAGE);
        assertFindsClass(rule.evaluate(importOnly(GeneratedOrigin.class, BoundaryTarget.class)), GeneratedOrigin.class);

        JavaClasses filtered = new ClassFileImporter()
                .withImportOption(location -> !location.contains("/fixtures/generated/"))
                .importClasses(GeneratedOrigin.class, BoundaryTarget.class);
        assertTrue(filtered.contain(BoundaryTarget.class));
        assertFalse(filtered.contain(GeneratedOrigin.class));
        assertMissing(rule.evaluate(filtered), "origin", generatedPackage, 1);
    }

    @Test
    void composesWithNativeRulesAndRetainsBothSourcesOfViolations() {
        JavaClasses scope = importOnly(DependencyOrigin.class, BoundaryTarget.class);
        ArchRule rules = CompositeArchRule.of(forbidInternalDependencies(ORIGIN_PACKAGE, TARGET_PACKAGE + ".old"))
                .and(nativeDependencyRule(ORIGIN_PACKAGE, TARGET_PACKAGE));

        var result = rules.evaluate(scope);
        var details = result.getFailureReport().getDetails();
        assertEquals(2, details.size());
        assertFindsClass(result, BoundaryTarget.class);
        assertTrue(details.stream().anyMatch(detail -> detail.contains("Missing target package")), details::toString);
        assertThrows(AssertionError.class, () -> rules.check(scope));
    }

    @Test
    void asAndBecauseChangeTheDescriptionAndPreserveTheContract() {
        ArchRule named = boundary().as("protect the target API").because("only the public entry point is supported");
        JavaClasses scopeWithoutTarget = importOnly(AllowedOrigin.class);

        assertTrue(named.getDescription().contains("protect the target API"));
        assertTrue(named.getDescription().contains("only the public entry point is supported"));
        assertMissing(named.evaluate(scopeWithoutTarget), "target", TARGET_PACKAGE, 1);
    }

    @Test
    void ruleAndThreadLocalEmptySelectionOptionsDoNotWeakenPresence() {
        JavaClasses empty = importOnly();
        ArchRule rule = boundary();

        assertBothMissing(rule.allowEmptyShould(true).evaluate(empty), 0);
        assertBothMissing(rule.allowEmptyShould(false).evaluate(empty), 0);
        ArchConfiguration.withThreadLocalScope(configuration -> {
            configuration.setProperty("archRule.failOnEmptyShould", "false");
            assertFalse(nativeDependencyRule(ORIGIN_PACKAGE, TARGET_PACKAGE).evaluate(empty).hasViolation());
            assertBothMissing(rule.evaluate(empty), 0);
        });
        assertThrows(AssertionError.class, () -> nativeDependencyRule(ORIGIN_PACKAGE, TARGET_PACKAGE).evaluate(empty));
    }

    @Test
    void reusingTheRuleRechecksPresenceAndKeepsDependencyDetailsStable() {
        ArchRule rule = boundary();
        JavaClasses complete = importOnly(AllowedOrigin.class, BoundaryTarget.class);
        JavaClasses partial = importOnly(AllowedOrigin.class);
        JavaClasses forbidden = importOnly(DependencyOrigin.class, DependencyOrigin.Call.class, BoundaryTarget.class);
        JavaClasses reordered = importOnly(BoundaryTarget.class, DependencyOrigin.Call.class, DependencyOrigin.class);

        rule.check(complete);
        assertMissing(rule.evaluate(partial), "target", TARGET_PACKAGE, 1);
        var details = rule.evaluate(forbidden).getFailureReport().getDetails();
        assertEquals(2, details.size());
        assertEquals(details, rule.evaluate(reordered).getFailureReport().getDetails());
        rule.check(complete);
    }

    @Test
    void independentlyRequiresPackagesAndReportsAllMissingSelectors() {
        ArchRule rule = PackageBoundaries.requirePackages(ORIGIN_PACKAGE, ORIGIN_PACKAGE + "..", TARGET_PACKAGE);
        rule.check(importOnly(AllowedOrigin.class, TargetWitness.class));
        var empty = rule.evaluate(importOnly()).getFailureReport().getDetails();
        assertEquals(3, empty.size(), empty::toString);
        assertTrue(empty.stream().allMatch(detail -> detail.contains("Missing required package")), empty::toString);
        assertMissing(rule.evaluate(importOnly(AllowedOrigin.class)), "required", TARGET_PACKAGE, 1);
    }

    @Test
    void requiresAnOrdinaryClassForStandalonePresence() {
        String metadataPackage = FIXTURES + ".metadata";
        JavaClasses scope = new ClassFileImporter().importPackages(metadataPackage);
        assertEquals(1, scope.size());
        assertTrue(scope.contain(metadataPackage + ".package-info"));
        assertMissing(PackageBoundaries.requirePackages(metadataPackage).evaluate(scope), "required", metadataPackage, 0);
    }

    @Test
    void generalizesStrictDependenciesAndKeepsNativePackageAnnotationEvidence() {
        String annotationPackage = PackageAnnotationOrigin.class.getPackageName();
        String bridgePackage = Bridge.class.getPackageName();
        ArchRule rule = forbidInternalDependencies(List.of(ORIGIN_PACKAGE, annotationPackage),
                List.of(TARGET_PACKAGE, bridgePackage));
        JavaClasses full = new ClassFileImporter().importPackages(ORIGIN_PACKAGE, annotationPackage,
                TARGET_PACKAGE, bridgePackage);
        assertTrue(full.contain(DependencyOrigin.class));
        assertTrue(full.contain(Bridge.class));
        assertTrue(full.contain(annotationPackage + ".package-info"));
        assertTrue(full.contain(BoundaryTarget.Marker.class));
        var result = rule.evaluate(full).getFailureReport().getDetails();
        assertTrue(result.stream().anyMatch(line -> line.contains(annotationPackage + ".package-info")
                && line.contains(BoundaryTarget.Marker.class.getName())), result::toString);
        assertTrue(result.stream().anyMatch(line -> line.contains(DependencyOrigin.ThroughBridge.class.getName())
                && line.contains(Bridge.class.getName())), result::toString);

        var partial = rule.evaluate(importOnly(AllowedOrigin.class, TargetWitness.class)).getFailureReport().getDetails();
        assertEquals(2, partial.size(), partial::toString);
        assertTrue(partial.stream().anyMatch(line -> line.contains("Missing origin") && line.contains(annotationPackage)));
        assertTrue(partial.stream().anyMatch(line -> line.contains("Missing target") && line.contains(bridgePackage)));
    }

    @Test
    void rejectsEmptyNullAndRepeatedRequiredSelectors() {
        assertThrows(IllegalArgumentException.class, PackageBoundaries::requirePackages);
        assertThrows(IllegalArgumentException.class, () -> PackageBoundaries.requirePackages((String[]) null));
        assertThrows(IllegalArgumentException.class, () -> PackageBoundaries.requirePackages((String) null));
        assertThrows(IllegalArgumentException.class, () -> PackageBoundaries.requirePackages(TARGET_PACKAGE, TARGET_PACKAGE));
        assertThrows(IllegalArgumentException.class, () -> forbidInternalDependencies(List.of(), List.of(TARGET_PACKAGE)));
        assertThrows(IllegalArgumentException.class,
                () -> forbidInternalDependencies(List.of(ORIGIN_PACKAGE), List.of(TARGET_PACKAGE, TARGET_PACKAGE)));
    }

    private static ArchRule boundary() {
        return forbidInternalDependencies(ORIGIN_PACKAGE, TARGET_PACKAGE);
    }

    private static void assertBothMissing(EvaluationResult result, int eligibleClasses) {
        List<String> details = result.getFailureReport().getDetails();
        assertEquals(2, details.size(), details::toString);
        assertTrue(details.get(0).contains("Missing origin package matching '" + ORIGIN_PACKAGE + "'"));
        assertTrue(details.get(1).contains("Missing target package matching '" + TARGET_PACKAGE + "'"));
        assertTrue(details.stream().allMatch(detail -> detail.contains(eligibleClasses + " eligible classes")));
    }

    private static void assertMissing(EvaluationResult result, String role, String selector, int eligibleClasses) {
        var details = result.getFailureReport().getDetails();
        assertEquals(1, details.size(), details::toString);
        String message = details.getFirst();
        assertTrue(message.contains("Missing " + role + " package matching '" + selector + "'"), () -> message);
        assertTrue(message.contains("(" + eligibleClasses + " eligible classes)"), () -> message);
        assertTrue(message.contains("Check the selector and the ClassFileImporter or @AnalyzeClasses scope"),
                () -> message);
    }

    private static void assertFindsClass(EvaluationResult result, Class<?> type) {
        var details = result.getFailureReport().getDetails();
        assertTrue(details.stream().anyMatch(detail -> detail.contains(type.getName())), details::toString);
    }
}
