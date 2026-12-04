package com.devguard.qualityscan;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Runs the real embedded PMD with the real DevGuard rule set on small fixture sources. The sources
 * are only parsed by PMD; they are never compiled or executed.
 */
class PmdFixtureTest {

	private static final String VIOLATING = """
			package demo;

			public class Sample {
			    void work() {
			        int leftover = 5;
			        try {
			            Integer.parseInt("x");
			        } catch (NumberFormatException e) {
			        }
			    }
			}
			""";

	private static final String CLEAN = """
			package demo;

			public class Clean {
			    int twice(int value) {
			        return value * 2;
			    }
			}
			""";

	@TempDir
	Path sandbox;

	Path workspace;

	PmdCodeQualityProvider provider;

	@BeforeEach
	void setUp() throws IOException {
		workspace = Files.createDirectories(sandbox.resolve("ws"));
		QualityProperties properties = new QualityProperties(sandbox, 100, 100_000, 1_000_000, 10,
				Duration.ofSeconds(60), 100);
		provider = new PmdCodeQualityProvider(new WorkspaceInspector(properties), new EmbeddedPmdRunner(),
				properties);
	}

	private void write(String relative, String content) throws IOException {
		Path file = workspace.resolve(relative);
		Files.createDirectories(file.getParent());
		Files.writeString(file, content);
	}

	@Test
	void detectsDeliberateViolationsWithRelativePathAndLine() throws IOException {
		write("src/main/java/demo/Sample.java", VIOLATING);

		QualityScanResult result = provider.analyze(workspace);

		assertThat(result.outcome()).isEqualTo(QualityScanOutcome.SUCCESS);
		assertThat(result.findings()).extracting(QualityFinding::ruleId)
			.contains("UnusedLocalVariable", "EmptyCatchBlock");
		QualityFinding unused = result.findings().stream()
			.filter(finding -> finding.ruleId().equals("UnusedLocalVariable"))
			.findFirst()
			.orElseThrow();
		assertThat(unused.path()).isEqualTo("src/main/java/demo/Sample.java");
		assertThat(unused.line()).isEqualTo(5);
		assertThat(unused.priority()).isBetween(1, 5);
		assertThat(result.tool().version()).isNotBlank().isNotEqualTo("unknown");
	}

	@Test
	void cleanSourceHasNoFindingsButStillReportsCoverage() throws IOException {
		write("Clean.java", CLEAN);

		QualityScanResult result = provider.analyze(workspace);

		assertThat(result.outcome()).isEqualTo(QualityScanOutcome.SUCCESS);
		assertThat(result.findings()).isEmpty();
		assertThat(result.coverage().filesAnalyzed()).isEqualTo(1);
		assertThat(result.coverage().javaFilesFound()).isEqualTo(1);
	}

	@Test
	void unparsableSourceIsAProcessingErrorNotACleanResult() throws IOException {
		write("Clean.java", CLEAN);
		write("Broken.java", "public class {");

		QualityScanResult result = provider.analyze(workspace);

		assertThat(result.outcome()).isEqualTo(QualityScanOutcome.PARTIAL);
		assertThat(result.coverage().processingErrors()).isEqualTo(1);
		assertThat(result.coverage().filesAnalyzed()).isEqualTo(1);
	}

	@Test
	void workspaceWithoutJavaIsUnsupported() throws IOException {
		write("pom.xml", "<project/>");

		QualityScanResult result = provider.analyze(workspace);

		assertThat(result.outcome()).isEqualTo(QualityScanOutcome.UNSUPPORTED);
	}
}
