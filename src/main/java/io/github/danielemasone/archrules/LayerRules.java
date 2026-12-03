package io.github.danielemasone.archrules;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.Architectures;
import com.tngtech.archunit.library.Architectures.LayeredArchitecture;
import java.util.List;
import java.util.Set;

/** Strict package-based configuration for ArchUnit's native layered architecture. */
public final class LayerRules {

    private LayerRules() {
    }

    /**
     * A named layer with one or more distinct selectors. A layer is optional when all its
     * selectors are optional. A layer can span unrelated packages inside the application.
     *
     * @param name unique layer name
     * @param packages required or optional package selectors, copied at construction
     */
    public record Layer(String name, List<PackageSelector> packages) {
        /** Validates the layer name and selectors. */
        public Layer {
            name = PolicySupport.name("layer", name);
            packages = PolicySupport.selectors("layer '" + name + "'", packages, false);
        }
    }

    /**
     * A directed dependency between distinct declared layers.
     *
     * @param origin layer from which the dependency originates
     * @param target layer on which the origin depends
     */
    public record Direction(String origin, String target) {
        /** Validates both names and rejects self directions. */
        public Direction {
            origin = PolicySupport.name("origin layer", origin);
            target = PolicySupport.name("target layer", target);
            if (origin.equals(target)) {
                throw new IllegalArgumentException("A layer direction must link different layers: '" + origin + "'");
            }
        }
    }

    /** Defines the meaning of the supplied directions. */
    public enum Mode {
        /** Only listed directions are permitted between different layers. */
        ALLOW_ONLY,
        /** All directions between different layers are permitted except those listed. */
        FORBID_LIST
    }

    /**
     * Requires explicit, unambiguous ownership of imported internal packages and their internal
     * dependency targets. Dependencies within a layer and dependencies outside the application
     * scope are allowed. Direction checks use ArchUnit's native layered architecture.
     *
     * @param applicationPackage required ArchUnit scope selector
     * @param layers one or more named layers with distinct names and unambiguous package assignments
     * @param mode whether the listed directions are allowed or forbidden
     * @param directions distinct listed cross-layer directions, possibly empty
     * @return a stateless rule with native ArchUnit composition
     * @throws IllegalArgumentException for invalid scope, lists, duplicate declarations, or unknown layer names
     */
    public static ArchRule enforce(String applicationPackage, List<Layer> layers, Mode mode,
            List<Direction> directions) {
        List<Layer> definitions = PolicySupport.list("layers", layers, false);
        PackageGroups groups = new PackageGroups("layer", applicationPackage, definitions.stream()
                .map(layer -> new PackageGroups.Group(layer.name(), layer.packages()))
                .toList());
        if (mode == null) {
            throw new IllegalArgumentException("Supply a layer direction mode");
        }
        List<Direction> declared = PolicySupport.list("layer directions", directions, true);
        PolicySupport.requireUnique("layer direction", declared, direction -> direction);
        List<String> names = definitions.stream().map(Layer::name).toList();
        for (Direction direction : declared) {
            if (!names.contains(direction.origin()) || !names.contains(direction.target())) {
                throw new IllegalArgumentException("Unknown layer in direction '" + direction.origin() + "' to '"
                        + direction.target() + "'");
            }
        }

        LayeredArchitecture nativeRule = nativeArchitecture(applicationPackage, definitions, mode, Set.copyOf(declared));
        String description = "validate required and unambiguous layers, then enforce " + nativeRule.getDescription();
        ArchRule validation = PolicySupport.onImport("validate layer packages in '" + applicationPackage + "'",
                (scope, events) -> {
                    if (groups.validate(scope, events)) {
                        groups.validateReferencedPackages(scope, events);
                    }
                });
        return PolicySupport.afterValidation(description, validation, () -> nativeRule);
    }

    private static LayeredArchitecture nativeArchitecture(String applicationPackage, List<Layer> layers, Mode mode,
            Set<Direction> declared) {
        LayeredArchitecture rule = Architectures.layeredArchitecture()
                .consideringOnlyDependenciesInAnyPackage(applicationPackage);
        // Presence is established by the guard, which checks every required selector and excludes descriptors.
        for (Layer layer : layers) {
            rule = rule.optionalLayer(layer.name()).definedBy(DescribedPredicate.describe(
                    PolicySupport.identifiers(layer.packages()),
                    (JavaClass type) -> PolicySupport.matches(layer.packages(), type.getPackageName())));
        }
        for (Layer origin : layers) {
            String[] allowed = layers.stream().map(Layer::name)
                    .filter(target -> !target.equals(origin.name()))
                    .filter(target -> declared.contains(new Direction(origin.name(), target)) == (mode == Mode.ALLOW_ONLY))
                    .toArray(String[]::new);
            if (allowed.length == layers.size() - 1) {
                continue;
            }
            rule = allowed.length == 0 ? rule.whereLayer(origin.name()).mayNotAccessAnyLayer()
                    : rule.whereLayer(origin.name()).mayOnlyAccessLayers(allowed);
        }
        return rule;
    }
}
