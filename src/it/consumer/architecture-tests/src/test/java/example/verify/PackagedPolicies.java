package example.verify;

import static io.github.danielemasone.archrules.PackageSelector.required;

import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.CompositeArchRule;
import io.github.danielemasone.archrules.CycleRules;
import io.github.danielemasone.archrules.DependencyRules;
import io.github.danielemasone.archrules.LayerRules;
import io.github.danielemasone.archrules.LayerRules.Direction;
import io.github.danielemasone.archrules.LayerRules.Layer;
import io.github.danielemasone.archrules.ModuleRules;
import io.github.danielemasone.archrules.ModuleRules.Module;
import io.github.danielemasone.archrules.PackageBoundaries;
import java.util.List;

final class PackagedPolicies {

    private static final String APP = "example.shop..";
    private static final String USE_CASE = "example.shop.ordering.usecase..";
    private static final String MODEL = "example.shop.ordering.model..";
    private static final String API = "example.shop.catalog.api..";
    private static final String STORE = "example.shop.catalog.store..";

    private static final List<Module> MODULES = List.of(
            new Module("ordering", List.of(required("example.shop.ordering..")), List.of(required(USE_CASE)), List.of("catalog")),
            new Module("catalog", List.of(required("example.shop.catalog..")), List.of(required(API)), List.of()));

    static final ArchRule LAYERS = LayerRules.enforce(APP, List.of(
                    new Layer("use cases", List.of(required(USE_CASE))),
                    new Layer("domain", List.of(required(MODEL))),
                    new Layer("catalog entry point", List.of(required(API))),
                    new Layer("catalog adapter", List.of(required(STORE)))),
            LayerRules.Mode.ALLOW_ONLY, List.of(new Direction("use cases", "domain"),
                    new Direction("use cases", "catalog entry point"), new Direction("catalog entry point", "catalog adapter")));
    static final ArchRule BOUNDARIES = ModuleRules.enforce(APP, MODULES);
    static final ArchRule DOMAIN = DependencyRules.keepDomainIndependent(APP, List.of(required(MODEL)),
            List.of(required(USE_CASE), required(STORE)), List.of("example.framework.."));

    static final ArchRule APPLICATION = CompositeArchRule.of(PackageBoundaries.requirePackages(MODEL, API))
            .and(LAYERS)
            .and(BOUNDARIES)
            .and(DOMAIN)
            .and(CycleRules.noModuleCycles(APP, MODULES))
            .as("govern ordering and catalog").because("architecture budgets are verified on the assembled classpath");

    private PackagedPolicies() {
    }
}
