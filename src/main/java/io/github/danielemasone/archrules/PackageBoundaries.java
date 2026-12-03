package io.github.danielemasone.archrules;

import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.util.Arrays;
import java.util.List;

/**
 * Stateless package presence and dependency rules for the explicitly imported classes.
 * Dependencies use ArchUnit's direct bytecode model, including edges from package descriptors
 * and references to resolved classes beyond the explicit import.
 */
public final class PackageBoundaries {

    private PackageBoundaries() {
    }

    /**
     * Requires an ordinary class for each selector independently. An empty import reports every
     * missing selector. Package or module descriptors cannot establish presence.
     *
     * @param packages one or more distinct ArchUnit package identifiers
     * @return a native ArchUnit rule
     * @throws IllegalArgumentException for an empty list or a null, blank, invalid, or duplicate selector
     */
    public static ArchRule requirePackages(String... packages) {
        List<PackageSelector> required = PolicySupport.requiredSelectors("required",
                packages == null ? null : Arrays.asList(packages));
        return PolicySupport.onImport("contain required packages " + PolicySupport.identifiers(required),
                (scope, events) -> scope.require("required", required, ignored -> true, events));
    }

    /**
     * Requires both selectors and forbids direct dependencies from the origin to the target.
     * Both endpoints are reported when missing. Dependencies are evaluated once both are present.
     *
     * @param originPackage ArchUnit package identifier selecting dependency origins
     * @param targetPackage ArchUnit package identifier selecting forbidden destinations
     * @return a native ArchUnit rule
     * @throws IllegalArgumentException if either identifier is null, blank, or invalid in ArchUnit
     */
    public static ArchRule forbidInternalDependencies(String originPackage, String targetPackage) {
        PackageSelector origin = PackageSelector.required("origin", originPackage);
        PackageSelector target = PackageSelector.required("target", targetPackage);
        return forbid(List.of(origin), List.of(target), "contain both endpoints and forbid direct dependencies from '"
                + originPackage + "' to '" + targetPackage + "'");
    }

    /**
     * Requires every origin and target selector and forbids direct dependencies from any selected
     * origin to any selected target. A class can satisfy different matching selectors.
     *
     * @param originPackages distinct required ArchUnit identifiers for dependency origins
     * @param targetPackages distinct required ArchUnit identifiers for forbidden destinations
     * @return a native ArchUnit rule
     * @throws IllegalArgumentException for an empty selector list or a null, blank, invalid, or duplicate selector
     */
    public static ArchRule forbidInternalDependencies(List<String> originPackages, List<String> targetPackages) {
        List<PackageSelector> origins = PolicySupport.requiredSelectors("origin", originPackages);
        List<PackageSelector> targets = PolicySupport.requiredSelectors("target", targetPackages);
        return forbid(origins, targets, "contain all endpoints and forbid direct dependencies from "
                + PolicySupport.identifiers(origins) + " to " + PolicySupport.identifiers(targets));
    }

    private static ArchRule forbid(List<PackageSelector> origins, List<PackageSelector> targets, String description) {
        return PolicySupport.onImport(description, (scope, events) -> {
            boolean originsPresent = scope.require("origin", origins, ignored -> true, events);
            boolean targetsPresent = scope.require("target", targets, ignored -> true, events);
            if (originsPresent && targetsPresent) {
                scope.dependencies(name -> PolicySupport.matches(origins, name))
                        .filter(dependency -> PolicySupport.matches(targets, dependency.getTargetClass().getPackageName()))
                        .sorted()
                        .forEach(dependency -> events.add(SimpleConditionEvent.violated(
                                dependency, dependency.getDescription())));
            }
        });
    }
}
