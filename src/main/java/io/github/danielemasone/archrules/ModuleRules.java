package io.github.danielemasone.archrules;

import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/** Explicit package-based module ownership, visibility, and permissions for static architecture tests. */
public final class ModuleRules {

    private ModuleRules() {
    }

    /**
     * A named module with explicit ownership selectors and a public API subset. Module packages
     * outside that subset are internal. Collections are copied and may be reused across rules.
     *
     * @param name unique module name
     * @param packages distinct selectors defining module membership within the application
     * @param apiPackages distinct public API selectors within the owning module, possibly empty
     * @param allowedModules distinct names of other modules this module may access, possibly empty
     */
    public record Module(String name, List<PackageSelector> packages, List<PackageSelector> apiPackages,
                         List<String> allowedModules) {
        /** Validates the name, selectors, and local permission declarations. */
        public Module {
            name = PolicySupport.name("module", name);
            packages = PolicySupport.selectors("module '" + name + "'", packages, false);
            apiPackages = PolicySupport.selectors("API of module '" + name + "'", apiPackages, true);
            allowedModules = PolicySupport.list("allowed modules of '" + name + "'", allowedModules, true);
            PolicySupport.requireUnique("allowed module of '" + name + "'", allowedModules, allowed -> allowed);
            for (String allowed : allowedModules) {
                PolicySupport.name("allowed module", allowed);
                if (name.equals(allowed)) {
                    throw new IllegalArgumentException("Module '" + name + "' cannot list itself as an allowed module");
                }
            }
        }
    }

    /**
     * Checks required modules and API selectors and enforces that all imported internal packages
     * belong to exactly one module. Cross-module dependencies require both an explicit permission
     * and a target package in the destination's public API. Same-module and external edges are allowed.
     * Required selectors of an optional module's API are checked when the module has an imported
     * ordinary class. Package scopes work across any number of Maven classpath entries.
     *
     * @param applicationPackage required ArchUnit application scope selector
     * @param modules one or more named modules with nonoverlapping ownership in the evaluated import
     * @return a native ArchUnit rule for module boundaries
     * @throws IllegalArgumentException for invalid scope, duplicate declarations, or invalid manifest permissions
     */
    public static ArchRule enforce(String applicationPackage, List<Module> modules) {
        List<Module> definitions = PolicySupport.list("modules", modules, false);
        PackageGroups groups = groups(applicationPackage, definitions);
        Map<String, Module> byName = definitions.stream().collect(Collectors.toUnmodifiableMap(Module::name, value -> value));
        validatePermissions(definitions, byName);

        return PolicySupport.onImport("enforce module ownership, API visibility and permissions in '" + applicationPackage
                + "' for " + definitions.stream().map(Module::name).toList(), (scope, events) -> {
                    boolean valid = groups.validate(scope, events);
                    for (Module module : definitions) {
                        Predicate<String> inModule = name -> groups.contains(name)
                                && PolicySupport.matches(module.packages(), name);
                        if (module.packages().stream().anyMatch(PackageSelector::isRequired)
                                || scope.hasOrdinaryPackage(inModule)) {
                            valid &= scope.require("API of module '" + module.name() + "'", module.apiPackages(),
                                    inModule, events);
                        }
                    }
                    if (valid) {
                        Map<String, List<String>> ownership = new HashMap<>();
                        scope.dependencies(groups::contains)
                                .filter(dependency -> groups.contains(dependency.getTargetClass().getPackageName()))
                                .sorted()
                                .forEach(dependency -> checkDependency(dependency, groups, byName, ownership, events));
                    }
                });
    }

    static PackageGroups groups(String applicationPackage, List<Module> definitions) {
        return new PackageGroups("module", applicationPackage, definitions.stream()
                .map(module -> new PackageGroups.Group(module.name(), module.packages()))
                .toList());
    }

    private static void validatePermissions(List<Module> definitions, Map<String, Module> byName) {
        for (Module origin : definitions) {
            for (String name : origin.allowedModules()) {
                Module target = byName.get(name);
                if (target == null) {
                    throw new IllegalArgumentException("Module '" + origin.name() + "' allows unknown module '" + name + "'");
                }
                if (target.apiPackages().isEmpty()) {
                    throw new IllegalArgumentException("Module '" + origin.name() + "' allows module '" + name
                            + "', which declares no API packages");
                }
            }
        }
    }

    private static void checkDependency(Dependency dependency, PackageGroups groups, Map<String, Module> modules,
            Map<String, List<String>> ownership, ConditionEvents events) {
        String originPackage = dependency.getOriginClass().getPackageName();
        String targetPackage = dependency.getTargetClass().getPackageName();
        List<String> targets = ownership.computeIfAbsent(targetPackage, groups::matchingNames);
        String problem = groups.assignmentProblem(targetPackage, targets);
        if (problem == null) {
            String origin = ownership.computeIfAbsent(originPackage, groups::matchingNames).getFirst();
            String target = targets.getFirst();
            if (origin.equals(target)) {
                return;
            }
            if (!modules.get(origin).allowedModules().contains(target)) {
                problem = "Module '" + origin + "' is not allowed to depend on module '" + target + "'.";
            } else if (!PolicySupport.matches(modules.get(target).apiPackages(), targetPackage)) {
                problem = "Module '" + origin + "' depends on an internal package of module '" + target + "'.";
            }
        }
        if (problem != null) {
            events.add(SimpleConditionEvent.violated(dependency, problem + " " + dependency.getDescription()));
        }
    }
}
