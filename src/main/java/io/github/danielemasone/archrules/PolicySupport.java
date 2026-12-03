package io.github.danielemasone.archrules;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.all;

import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.lang.AbstractClassesTransformer;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ClassesTransformer;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.EvaluationResult;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

final class PolicySupport {

    // One item even for an empty import, so native empty-selection settings cannot weaken presence.
    private static final ClassesTransformer<JavaClasses> IMPORT_SCOPE =
            new AbstractClassesTransformer<>("imported classes") {
                @Override
                public Iterable<JavaClasses> doTransform(JavaClasses classes) {
                    return List.of(classes);
                }
            };

    private PolicySupport() {
    }

    static ArchRule onImport(String description, BiConsumer<Scope, ConditionEvents> condition) {
        return all(IMPORT_SCOPE).should(new ArchCondition<>(description) {
            @Override
            public void check(JavaClasses classes, ConditionEvents events) {
                condition.accept(new Scope(classes), events);
            }
        });
    }

    static ArchRule afterValidation(String description, ArchRule validation, Supplier<ArchRule> delegate) {
        return new ValidatedRule(description, validation, delegate);
    }

    static <T> List<T> list(String role, List<T> values, boolean allowEmpty) {
        if (values == null || (!allowEmpty && values.isEmpty())) {
            throw new IllegalArgumentException("Supply " + (allowEmpty ? "a list of " : "at least one ") + role);
        }
        if (values.stream().anyMatch(value -> value == null)) {
            throw new IllegalArgumentException("The list of " + role + " must not contain null");
        }
        return List.copyOf(values);
    }

    static <T> void requireUnique(String role, List<T> values, Function<T, ?> key) {
        Set<Object> seen = new HashSet<>();
        for (T value : values) {
            Object identifier = key.apply(value);
            if (!seen.add(identifier)) {
                throw new IllegalArgumentException("Duplicate " + role + " '" + identifier + "'");
            }
        }
    }

    static List<PackageSelector> selectors(String role, List<PackageSelector> values, boolean allowEmpty) {
        List<PackageSelector> selectors = list(role + " package selectors", values, allowEmpty);
        requireUnique(role + " package selector", selectors, PackageSelector::pattern);
        return selectors;
    }

    static List<PackageSelector> requiredSelectors(String role, List<String> patterns) {
        return selectors(role, list(role + " package selectors", patterns, false).stream()
                .map(pattern -> PackageSelector.required(role, pattern))
                .toList(), false);
    }

    static String identifiers(List<PackageSelector> selectors) {
        return selectors.stream().map(selector -> "'" + selector.pattern() + "'")
                .collect(Collectors.joining(", "));
    }

    static String name(String role, String value) {
        if (value == null || value.isBlank() || !value.equals(value.strip())) {
            throw new IllegalArgumentException("Supply a nonblank " + role + " name without surrounding whitespace");
        }
        return value;
    }

    static boolean matches(List<PackageSelector> selectors, String packageName) {
        return selectors.stream().anyMatch(selector -> selector.matches(packageName));
    }

    private static boolean isOrdinaryClass(JavaClass type) {
        return !type.getSimpleName().equals("package-info") && !type.getSimpleName().equals("module-info");
    }

    static final class Scope {

        private final JavaClasses classes;
        private final Set<String> packages = new TreeSet<>();
        private final Set<String> ordinaryPackages = new TreeSet<>();
        private int eligibleClasses;

        Scope(JavaClasses classes) {
            this.classes = classes;
            for (JavaClass candidate : classes) {
                packages.add(candidate.getPackageName());
                if (isOrdinaryClass(candidate)) {
                    ordinaryPackages.add(candidate.getPackageName());
                    eligibleClasses++;
                }
            }
        }

        boolean require(String role, List<PackageSelector> selectors, Predicate<String> inScope,
                ConditionEvents events) {
            boolean present = true;
            for (PackageSelector selector : selectors) {
                if (selector.isRequired() && !hasOrdinaryPackage(inScope.and(selector::matches))) {
                    report(events, "Missing " + role + " package matching '" + selector.pattern()
                            + "' in the supplied ArchUnit import (" + eligibleClasses
                            + " eligible classes). Check the selector and the ClassFileImporter or @AnalyzeClasses scope.");
                    present = false;
                }
            }
            return present;
        }

        boolean hasOrdinaryPackage(Predicate<String> matches) {
            return ordinaryPackages.stream().anyMatch(matches);
        }

        Stream<String> packages() {
            return packages.stream();
        }

        boolean containsPackage(String name) {
            return packages.contains(name);
        }

        Stream<Dependency> dependencies(Predicate<String> origins) {
            return classes.stream()
                    .filter(type -> origins.test(type.getPackageName()))
                    .flatMap(type -> type.getDirectDependenciesFromSelf().stream());
        }

        void report(ConditionEvents events, String message) {
            events.add(SimpleConditionEvent.violated(classes, message));
        }
    }

    private record ValidatedRule(String description, ArchRule validation, Supplier<ArchRule> delegate) implements ArchRule {

        @Override
        public String getDescription() {
            return description;
        }

        @Override
        public void check(JavaClasses classes) {
            Assertions.check(this, classes);
        }

        @Override
        public EvaluationResult evaluate(JavaClasses classes) {
            EvaluationResult checks = validation.as(description).evaluate(classes);
            return checks.hasViolation() ? checks : delegate.get().as(description).evaluate(classes);
        }

        @Override
        public ArchRule as(String description) {
            return new ValidatedRule(Objects.requireNonNull(description, "description"), validation, delegate);
        }

        @Override
        public ArchRule because(String reason) {
            return as(description + ", because " + reason);
        }

        @Override
        public ArchRule allowEmptyShould(boolean allowEmptyShould) {
            return new ValidatedRule(description, validation, () -> delegate.get().allowEmptyShould(allowEmptyShould));
        }
    }
}
