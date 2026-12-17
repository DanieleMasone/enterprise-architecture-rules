import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import io.github.danielemasone.archrules.LayerRules;
import io.github.danielemasone.archrules.ModuleRules;
import io.github.danielemasone.archrules.PackageBoundaries;
import java.lang.reflect.RecordComponent;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;

/** Separate JVM for the unchanged packaged tests compiled against the published API. */
public final class CompatibilityRunner {
    public static void main(String[] args) throws Exception {
        Class<?> api = PackageBoundaries.class;
        var resources = Collections.list(api.getClassLoader().getResources(api.getName().replace('.', '/') + ".class"));
        Path loaded = Path.of(api.getProtectionDomain().getCodeSource().getLocation().toURI());
        if (resources.size() != 1 || !loaded.equals(Path.of(args[0]))) {
            throw new AssertionError("Unexpected library on the consumer classpath");
        }

        // Swapping two String or List components can leave the constructor descriptor intact.
        components(LayerRules.Direction.class, "origin", "target");
        components(LayerRules.Layer.class, "name", "packages");
        components(ModuleRules.Module.class, "name", "packages", "apiPackages", "allowedModules");
        System.setProperty("consumer.release", Integer.toString(Runtime.version().feature()));
        var request = LauncherDiscoveryRequestBuilder.request();
        for (String suite : Arrays.copyOfRange(args, 1, args.length)) {
            request.selectors(selectClass(suite));
        }
        var summary = new SummaryGeneratingListener();
        LauncherFactory.create().execute(request.build(), summary, new TestExecutionListener() {
            @Override
            public void executionFinished(TestIdentifier test, TestExecutionResult result) {
                if (test.isTest() && result.getStatus() == TestExecutionResult.Status.SUCCESSFUL) {
                    var id = test.getUniqueIdObject();
                    System.out.println("PASS " + id.getEngineId().orElseThrow() + " "
                            + id.getSegments().get(1).getValue() + " " + test.getLegacyReportingName());
                }
            }
        });
        var result = summary.getSummary();
        for (var failure : result.getFailures()) {
            if (failure.getException() instanceof LinkageError error) {
                throw error;
            }
        }
        if (result.getTotalFailureCount() != 0 || result.getTestsFoundCount() == 0
                || result.getTestsFoundCount() != result.getTestsSucceededCount()
                || result.getContainersSkippedCount() != 0 || result.getContainersAbortedCount() != 0) {
            throw new AssertionError("Incomplete or failed binary consumer run");
        }
    }

    private static void components(Class<?> type, String... names) {
        if (!type.isRecord() || !Arrays.stream(type.getRecordComponents()).map(RecordComponent::getName)
                .toList().equals(List.of(names))) {
            throw new AssertionError("Record component names or order changed");
        }
    }
}
