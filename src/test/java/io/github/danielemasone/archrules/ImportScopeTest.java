package io.github.danielemasone.archrules;

import static io.github.danielemasone.archrules.NativeArchUnitBaselineTest.ORIGIN_PACKAGE;
import static io.github.danielemasone.archrules.NativeArchUnitBaselineTest.TARGET_PACKAGE;
import static io.github.danielemasone.archrules.PackageBoundaries.forbidInternalDependencies;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.Location;
import io.github.danielemasone.archrules.fixtures.origin.AllowedOrigin;
import io.github.danielemasone.archrules.fixtures.origin.DependencyOrigin;
import io.github.danielemasone.archrules.fixtures.target.BoundaryTarget;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;

class ImportScopeTest {

    @Test
    void checksADependencyAcrossDirectoryAndJarOutputs() throws IOException {
        Path workspace = Files.createTempDirectory(Path.of("target"), "module-fixtures-");
        Path originOutput = Files.createDirectory(workspace.resolve("origin-classes"));
        writeClass(originOutput, AllowedOrigin.class);
        writeClass(originOutput, DependencyOrigin.class);

        Path targetJar = workspace.resolve("target-module.jar");
        try (var jar = new JarOutputStream(Files.newOutputStream(targetJar));
                InputStream bytes = classBytes(BoundaryTarget.class)) {
            jar.putNextEntry(new JarEntry(classEntry(BoundaryTarget.class)));
            bytes.transferTo(jar);
        }

        JavaClasses combined;
        try (JarFile module = new JarFile(targetJar.toFile())) {
            combined = new ClassFileImporter().importLocations(List.of(Location.of(originOutput), Location.of(module)));
        }
        assertEquals(3, combined.size());
        assertTrue(combined.contain(AllowedOrigin.class));
        assertTrue(combined.contain(DependencyOrigin.class));
        assertTrue(combined.contain(BoundaryTarget.class));

        var rule = forbidInternalDependencies(ORIGIN_PACKAGE, TARGET_PACKAGE);
        var crossModuleDetails = rule.evaluate(combined).getFailureReport().getDetails();
        assertEquals(1, crossModuleDetails.size(), crossModuleDetails::toString);
        assertTrue(crossModuleDetails.getFirst().contains(DependencyOrigin.class.getName()));
        assertTrue(crossModuleDetails.getFirst().contains(BoundaryTarget.class.getName()));

        JavaClasses partial = new ClassFileImporter().importPath(originOutput);
        assertEquals(2, partial.size());
        assertFalse(partial.contain(BoundaryTarget.class));
        var partialDetails = rule.evaluate(partial).getFailureReport().getDetails();
        assertEquals(1, partialDetails.size(), partialDetails::toString);
        assertTrue(partialDetails.getFirst().contains("Missing target package matching '" + TARGET_PACKAGE + "'"),
                partialDetails::toString);
    }

    private static void writeClass(Path output, Class<?> type) throws IOException {
        Path classFile = output.resolve(classEntry(type));
        Files.createDirectories(classFile.getParent());
        try (InputStream bytes = classBytes(type)) {
            Files.copy(bytes, classFile);
        }
    }

    private static InputStream classBytes(Class<?> type) {
        return Objects.requireNonNull(type.getResourceAsStream("/" + classEntry(type)));
    }

    private static String classEntry(Class<?> type) {
        return type.getName().replace('.', '/') + ".class";
    }
}
