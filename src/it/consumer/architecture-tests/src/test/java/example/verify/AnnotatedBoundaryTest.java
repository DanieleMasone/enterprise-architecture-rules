package example.verify;

import static io.github.danielemasone.archrules.PackageBoundaries.forbidInternalDependencies;

import com.tngtech.archunit.core.importer.ImportOption.DoNotIncludeTests;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

@AnalyzeClasses(packages = {"example.origin", "example.target"}, importOptions = DoNotIncludeTests.class)
class AnnotatedBoundaryTest {

    @ArchTest
    static final ArchRule gatewayDoesNotCallConsumers = forbidInternalDependencies("example.target", "example.origin");
}
