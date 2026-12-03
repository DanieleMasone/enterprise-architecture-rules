package io.github.danielemasone.archrules;

import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.util.List;
import java.util.function.Predicate;

/** Stateless direct-dependency policies within a consumer-defined application scope. */
public final class DependencyRules {

    private DependencyRules() {
    }

    /**
     * Allows selected origins to use their own exact package and explicitly allowed internal
     * destinations. Other in-scope destinations are violations, even if they were only resolved
     * as dependency targets. Dependencies outside the application scope are ignored.
     *
     * @param applicationPackage required ArchUnit selector defining the internal application
     * @param origins one or more required or optional selectors within the application
     * @param allowedDestinations required or optional selectors within the application, possibly empty
     * @return a native ArchUnit rule validating presence and direct dependencies
     * @throws IllegalArgumentException for invalid scope, lists, or duplicate selectors within a list
     */
    public static ArchRule allowOnlyInternalDependencies(String applicationPackage, List<PackageSelector> origins,
            List<PackageSelector> allowedDestinations) {
        PackageSelector application = PackageSelector.required("application", applicationPackage);
        List<PackageSelector> selectedOrigins = PolicySupport.selectors("origin", origins, false);
        List<PackageSelector> allowed = PolicySupport.selectors("allowed destination", allowedDestinations, true);

        return PolicySupport.onImport("allow direct internal dependencies from "
                + PolicySupport.identifiers(selectedOrigins) + " only to the same package or ["
                + PolicySupport.identifiers(allowed) + "] within '" + applicationPackage + "'", (scope, events) -> {
                    boolean appPresent = scope.require("application", List.of(application), application::matches, events);
                    boolean originsPresent = scope.require("origin", selectedOrigins, application::matches, events);
                    boolean destinationsPresent = scope.require("allowed destination", allowed, application::matches, events);
                    if (appPresent && originsPresent && destinationsPresent) {
                        scope.dependencies(name -> application.matches(name) && PolicySupport.matches(selectedOrigins, name))
                                .filter(dependency -> {
                                    String target = dependency.getTargetClass().getPackageName();
                                    return application.matches(target)
                                            && !target.equals(dependency.getOriginClass().getPackageName())
                                            && !PolicySupport.matches(allowed, target);
                                })
                                .sorted()
                                .forEach(dependency -> events.add(SimpleConditionEvent.violated(
                                        dependency, dependency.getDescription())));
                    }
                });
    }

    /**
     * Forbids selected domain packages from depending directly on selected internal destinations
     * or restricted external packages. Framework targets outside the application are checked by
     * pattern without requiring the framework to be present in the import or on the classpath.
     *
     * @param applicationPackage required ArchUnit selector defining the internal application
     * @param domains one or more required or optional domain selectors within the application
     * @param forbiddenInternal required or optional destinations within the application, possibly empty
     * @param forbiddenExternal ArchUnit identifiers outside the application, possibly empty
     * @return a native ArchUnit rule validating presence and direct dependencies
     * @throws IllegalArgumentException for invalid scope, invalid lists, duplicate selectors, or no restrictions
     */
    public static ArchRule keepDomainIndependent(String applicationPackage, List<PackageSelector> domains,
            List<PackageSelector> forbiddenInternal, List<String> forbiddenExternal) {
        PackageSelector application = PackageSelector.required("application", applicationPackage);
        List<PackageSelector> selectedDomains = PolicySupport.selectors("domain", domains, false);
        List<PackageSelector> internal = PolicySupport.selectors("forbidden internal", forbiddenInternal, true);
        List<PackageSelector> external = PolicySupport.selectors("forbidden external",
                PolicySupport.list("forbidden external package selectors", forbiddenExternal, true).stream()
                        .map(PackageSelector::optional)
                        .toList(), true);
        if (internal.isEmpty() && external.isEmpty()) {
            throw new IllegalArgumentException("Supply at least one internal or external domain restriction");
        }

        return PolicySupport.onImport("keep domain packages " + PolicySupport.identifiers(selectedDomains)
                + " within '" + applicationPackage + "' independent of internal [" + PolicySupport.identifiers(internal)
                + "] and external [" + PolicySupport.identifiers(external) + "]", (scope, events) -> {
                    Predicate<String> inApplication = application::matches;
                    boolean appPresent = scope.require("application", List.of(application), inApplication, events);
                    boolean domainsPresent = scope.require("domain", selectedDomains, inApplication, events);
                    boolean internalPresent = scope.require("forbidden internal", internal, inApplication, events);
                    if (appPresent && domainsPresent && internalPresent) {
                        scope.dependencies(inApplication.and(name -> PolicySupport.matches(selectedDomains, name)))
                                .filter(dependency -> {
                                    String target = dependency.getTargetClass().getPackageName();
                                    return PolicySupport.matches(inApplication.test(target) ? internal : external, target);
                                })
                                .sorted()
                                .forEach(dependency -> events.add(SimpleConditionEvent.violated(
                                        dependency, dependency.getDescription())));
                    }
                });
    }
}
