package io.github.danielemasone.archrules;

import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class PackageGroups {

    private final String kind;
    private final PackageSelector application;
    private final List<Group> groups;

    PackageGroups(String kind, String applicationPackage, List<Group> groups) {
        this.kind = kind;
        this.application = PackageSelector.required("application", applicationPackage);
        this.groups = groups;
        PolicySupport.requireUnique(kind + " name", groups, Group::name);
        Map<String, String> owners = new HashMap<>();
        for (Group group : groups) {
            for (PackageSelector selector : group.selectors()) {
                String previous = owners.putIfAbsent(selector.pattern(), group.name());
                if (previous != null) {
                    throw new IllegalArgumentException("The " + kind + " package selector '" + selector.pattern()
                            + "' is declared in both '" + previous + "' and '" + group.name() + "'");
                }
            }
        }
    }

    boolean contains(String packageName) {
        return application.matches(packageName);
    }

    List<String> matchingNames(String packageName) {
        return groups.stream()
                .filter(group -> PolicySupport.matches(group.selectors(), packageName))
                .map(Group::name)
                .sorted()
                .toList();
    }

    boolean validate(PolicySupport.Scope scope, ConditionEvents events) {
        boolean valid = scope.require("application", List.of(application), this::contains, events);
        for (Group group : groups) {
            valid &= scope.require(kind + " '" + group.name() + "'", group.selectors(), this::contains, events);
        }
        List<String> problems = scope.packages()
                .filter(this::contains)
                .map(name -> assignmentProblem(name, matchingNames(name)))
                .filter(problem -> problem != null)
                .toList();
        problems.forEach(problem -> scope.report(events, problem));
        return valid && problems.isEmpty();
    }

    void validateReferencedPackages(PolicySupport.Scope scope, ConditionEvents events) {
        scope.dependencies(this::contains)
                .filter(dependency -> {
                    String target = dependency.getTargetClass().getPackageName();
                    return contains(target) && !scope.containsPackage(target);
                })
                .sorted()
                .forEach(dependency -> {
                    String target = dependency.getTargetClass().getPackageName();
                    String problem = assignmentProblem(target, matchingNames(target));
                    if (problem != null) {
                        events.add(SimpleConditionEvent.violated(dependency, problem + " " + dependency.getDescription()));
                    }
                });
    }

    String assignmentProblem(String packageName, List<String> names) {
        if (names.isEmpty()) {
            return "Unclassified internal package '" + packageName + "' matches no " + kind
                    + " in application scope '" + application.pattern() + "'.";
        }
        if (names.size() > 1) {
            return "Ambiguous internal package '" + packageName + "' matches multiple " + kind + " definitions "
                    + names + " in application scope '" + application.pattern() + "'.";
        }
        return null;
    }

    record Group(String name, List<PackageSelector> selectors) {
    }
}
