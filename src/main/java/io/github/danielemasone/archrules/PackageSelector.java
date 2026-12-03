package io.github.danielemasone.archrules;

import com.tngtech.archunit.core.domain.PackageMatcher;

/**
 * An immutable ArchUnit package pattern and its presence requirement. Optional selectors still
 * participate in dependency evaluation when they match.
 */
public final class PackageSelector {

    private final String pattern;
    private final boolean required;
    private final PackageMatcher matcher;

    private PackageSelector(String role, String pattern, boolean required) {
        if (pattern == null || pattern.isBlank()) {
            throw new IllegalArgumentException("The " + role + " package selector must have a value");
        }
        try {
            matcher = PackageMatcher.of(pattern);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException(
                    "Invalid " + role + " package selector '" + pattern + "': " + invalid.getMessage(), invalid);
        }
        this.pattern = pattern;
        this.required = required;
    }

    /**
     * Selects packages and requires a matching ordinary class in the supplied, policy-scoped import.
     *
     * @param pattern ArchUnit package identifier
     * @return a required selector
     * @throws IllegalArgumentException if the pattern is null, blank, or malformed
     */
    public static PackageSelector required(String pattern) {
        return required("required", pattern);
    }

    /**
     * Selects packages without requiring any of their classes to be imported.
     *
     * @param pattern ArchUnit package identifier
     * @return an optional selector
     * @throws IllegalArgumentException if the pattern is null, blank, or malformed
     */
    public static PackageSelector optional(String pattern) {
        return new PackageSelector("optional", pattern, false);
    }

    /**
     * Exposes the configured identifier for diagnostics or policy documentation.
     *
     * @return the unchanged ArchUnit package identifier
     */
    public String pattern() {
        return pattern;
    }

    /**
     * Indicates whether evaluation checks for an ordinary class matching the selector.
     *
     * @return true for required selectors, false for optional selectors
     */
    public boolean isRequired() {
        return required;
    }

    static PackageSelector required(String role, String pattern) {
        return new PackageSelector(role, pattern, true);
    }

    boolean matches(String packageName) {
        return matcher.matches(packageName);
    }
}
