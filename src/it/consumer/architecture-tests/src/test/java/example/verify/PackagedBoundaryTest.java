package example.verify;

import static io.github.danielemasone.archrules.PackageBoundaries.forbidInternalDependencies;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import example.origin.Caller;
import example.shop.catalog.api.CatalogApi;
import example.shop.ordering.usecase.OrderService;
import example.target.Gateway;
import io.github.danielemasone.archrules.CycleRules;
import io.github.danielemasone.archrules.DependencyRules;
import io.github.danielemasone.archrules.LayerRules;
import io.github.danielemasone.archrules.ModuleRules;
import io.github.danielemasone.archrules.PackageBoundaries;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarFile;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathFactory;
import javax.xml.xpath.XPathNodes;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class PackagedBoundaryTest {

    private static JavaClasses scope;

    @BeforeAll
    static void importApplicationClasses() {
        scope = new ClassFileImporter().importClasses(Caller.class, Gateway.class);
        assertTrue(scope.contain(Caller.class));
        assertTrue(scope.contain(Gateway.class));
    }

    @Test
    void acceptsTheAllowedDirection() {
        forbidInternalDependencies("example.target", "example.origin").check(scope);
    }

    @Test
    void diagnosesAForbiddenMethodCall() {
        var error = assertThrows(AssertionError.class,
                () -> forbidInternalDependencies("example.origin", "example.target").check(scope));

        assertTrue(error.getMessage().contains("example.origin.Caller.currentValue"), error::getMessage);
        assertTrue(error.getMessage().contains("example.target.Gateway.value"), error::getMessage);
    }

    @Test
    void diagnosesAStaleDestination() {
        var error = assertThrows(AssertionError.class,
                () -> forbidInternalDependencies("example.origin", "example.renamed").check(scope));

        assertTrue(error.getMessage().contains("Missing target package matching 'example.renamed'"), error::getMessage);
        assertTrue(error.getMessage().contains("2 eligible classes"), error::getMessage);
    }

    @Test
    void resolvesTheStagedJarAndOnlyTheIntendedProductionDependency() throws Exception {
        Path repository = Path.of(System.getProperty("maven.repo.local")).toAbsolutePath().normalize();
        Path library = jarLocation(PackageBoundaries.class);
        Path archUnit = jarLocation(ArchRule.class);

        String version = System.getProperty("consumer.library.version");
        Path coordinatePath = Path.of("io/github/danielemasone/enterprise-architecture-rules", version,
                "enterprise-architecture-rules-" + version + ".jar");
        assertEquals(repository.resolve(coordinatePath), library, "Resolve the restored coordinates from the isolated repository");
        for (Class<?> ruleFactory : List.of(DependencyRules.class, LayerRules.class, ModuleRules.class, CycleRules.class)) {
            assertEquals(library, jarLocation(ruleFactory), ruleFactory::getName);
        }
        assertTrue(archUnit.startsWith(repository), "ArchUnit JAR must come from the isolated repository");
        assertEquals("archunit-" + System.getProperty("consumer.archunit.version") + ".jar",
                archUnit.getFileName().toString());

        var parser = DocumentBuilderFactory.newDefaultInstance();
        parser.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        parser.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        try (var packaged = new JarFile(library.toFile())) {
            var pom = packaged.getJarEntry("META-INF/maven/io.github.danielemasone/enterprise-architecture-rules/pom.xml");
            assertNotNull(pom);
            try (var content = packaged.getInputStream(pom)) {
                var model = parser.newDocumentBuilder().parse(content);
                var xpath = XPathFactory.newDefaultInstance().newXPath();
                XPathNodes production = xpath.evaluateExpression(
                        "/project/dependencies/dependency[not(scope = 'test')]", model, XPathNodes.class);
                assertEquals(1, production.size());
                assertEquals("com.tngtech.archunit:archunit",
                        xpath.evaluate("concat(groupId, ':', artifactId)", production.get(0)));
            }
        }
    }

    @Test
    void usesJava21LibraryBytecodeAndTheSelectedConsumerBytecode() throws IOException {
        assertEquals(65, classMajorVersion(PackageBoundaries.class));
        int consumerRelease = Integer.parseInt(System.getProperty("consumer.release"));
        int expectedRelease = Runtime.version().feature() == 25 ? 25 : 21;
        assertEquals(expectedRelease, consumerRelease, "JDK 25 must activate the Java 25 consumer profile");
        assertEquals(consumerRelease + 44, classMajorVersion(Caller.class));
        assertEquals(consumerRelease + 44, classMajorVersion(Gateway.class));
        assertEquals(consumerRelease + 44, classMajorVersion(CatalogApi.class));
        assertEquals(consumerRelease + 44, classMajorVersion(OrderService.class));
    }

    private static Path jarLocation(Class<?> type) throws URISyntaxException {
        Path location = Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).normalize();
        assertTrue(Files.isRegularFile(location), "Expected a packaged JAR for " + type.getName());
        return location;
    }

    private static int classMajorVersion(Class<?> type) throws IOException {
        String resource = "/" + type.getName().replace('.', '/') + ".class";
        try (var input = type.getResourceAsStream(resource)) {
            assertNotNull(input);
            var header = new DataInputStream(input);
            assertEquals(0xCAFEBABE, header.readInt());
            header.readUnsignedShort();
            return header.readUnsignedShort();
        }
    }
}
