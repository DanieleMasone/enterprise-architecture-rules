package io.github.danielemasone.archrules;

import com.tngtech.archunit.ArchConfiguration;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.PackageMatcher;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.library.dependencies.SliceAssignment;
import com.tngtech.archunit.library.dependencies.SliceIdentifier;
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.IntStream;

/**
 * Strict scope and grouping for ArchUnit's native cycle detector.
 * A configured {@code cycles.maxNumberToDetect} must be a positive integer. An invalid limit
 * is reported as a violation because it can otherwise prevent any cycles from being reported.
 */
public final class CycleRules {

    private static final String DETECTION_LIMIT = "cycles.maxNumberToDetect";

    private CycleRules() {
    }

    /**
     * Checks cycles between groups identified by the captures of an ArchUnit package pattern.
     * The application and grouping each require an eligible class in the explicit import.
     * Classes outside scope or without a matching capture do not participate. Native ArchUnit
     * uses direct dependencies between participating slices to detect cycles.
     *
     * @param applicationPackage required ArchUnit application scope selector
     * @param groupingPackage ArchUnit selector with one or more capturing groups, for example
     *                        {@code example.shop.(*)..}
     * @return a stateless rule using native ArchUnit slice cycle detection
     * @throws IllegalArgumentException for invalid selectors or a grouping selector with no capture
     */
    public static ArchRule noPackageCycles(String applicationPackage, String groupingPackage) {
        PackageSelector application = PackageSelector.required("application", applicationPackage);
        PackageSelector grouping = PackageSelector.required("cycle grouping", groupingPackage);
        if (!groupingPackage.contains("(")) {
            throw new IllegalArgumentException("The cycle grouping selector must contain a package capture: '"
                    + groupingPackage + "'");
        }
        PackageMatcher matcher = PackageMatcher.of(groupingPackage);
        String description = "be free of cycles between package groups '" + groupingPackage
                + "' within '" + applicationPackage + "'";
        SliceAssignment assignment = assignment(description, type -> {
            if (!application.matches(type.getPackageName())) {
                return SliceIdentifier.ignore();
            }
            return matcher.match(type.getPackageName())
                    .map(result -> SliceIdentifier.of(IntStream.rangeClosed(1, result.getNumberOfGroups())
                            .mapToObj(result::getGroup).toList()))
                    .orElseGet(SliceIdentifier::ignore);
        });
        return noCycles(description, (scope, events) -> {
            scope.require("application", List.of(application), application::matches, events);
            scope.require("cycle grouping", List.of(grouping), application::matches, events);
        }, assignment);
    }

    /**
     * Checks cycles between explicit named module scopes. This topology check uses module
     * membership selectors. Compose with {@link ModuleRules#enforce} to validate API packages and
     * permissions. Only imported, assigned classes participate in the native graph.
     *
     * @param applicationPackage required ArchUnit application scope selector
     * @param modules one or more uniquely named module definitions
     * @return a stateless rule using native ArchUnit slice cycle detection
     * @throws IllegalArgumentException for invalid scope or duplicate module definitions
     */
    public static ArchRule noModuleCycles(String applicationPackage, List<ModuleRules.Module> modules) {
        List<ModuleRules.Module> definitions = PolicySupport.list("modules", modules, false);
        PackageGroups groups = ModuleRules.groups(applicationPackage, definitions);
        String description = "be free of cycles between modules "
                + definitions.stream().map(ModuleRules.Module::name).toList() + " within '" + applicationPackage + "'";
        SliceAssignment assignment = assignment(description, type -> {
            String name = type.getPackageName();
            if (groups.contains(name)) {
                List<String> owners = groups.matchingNames(name);
                if (owners.size() == 1) {
                    return SliceIdentifier.of(owners.getFirst());
                }
            }
            return SliceIdentifier.ignore();
        });
        return noCycles(description, groups::validate, assignment);
    }

    private static ArchRule noCycles(String description, BiConsumer<PolicySupport.Scope, ConditionEvents> scopeValidation,
            SliceAssignment assignment) {
        ArchRule validation = PolicySupport.onImport("validate cycle scope and detection limit", (scope, events) -> {
            scopeValidation.accept(scope, events);
            if (!hasPositiveDetectionLimit()) {
                scope.report(events, "ArchUnit property '" + DETECTION_LIMIT
                        + "' must be a positive integer so cycles can be reported.");
            }
        });
        // ArchUnit's cycle condition collects the current graph during evaluation.
        return PolicySupport.afterValidation(description, validation,
                () -> SlicesRuleDefinition.slices().assignedFrom(assignment).should().beFreeOfCycles());
    }

    private static boolean hasPositiveDetectionLimit() {
        ArchConfiguration config = ArchConfiguration.get();
        if (!config.containsProperty(DETECTION_LIMIT)) {
            return true;
        }
        try {
            return Integer.parseInt(config.getProperty(DETECTION_LIMIT)) > 0;
        } catch (NumberFormatException invalid) {
            return false;
        }
    }

    private static SliceAssignment assignment(String description, Function<JavaClass, SliceIdentifier> identify) {
        return new SliceAssignment() {
            @Override
            public String getDescription() {
                return description;
            }

            @Override
            public SliceIdentifier getIdentifierOf(JavaClass javaClass) {
                return identify.apply(javaClass);
            }
        };
    }
}
