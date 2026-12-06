package com.devguard.qualityscan;

import static org.assertj.core.api.Assertions.assertThat;

import com.devguard.qualityscan.PmdRunner.RawPmdReport;
import com.devguard.qualityscan.PmdRunner.RawProcessingError;
import com.devguard.qualityscan.PmdRunner.RawViolation;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Uses a fake PMD runner, so these tests check mapping, bounds and failure handling only. */
class PmdCodeQualityProviderTest {

	private static final Instant NOW = Instant.parse("2026-12-04T10:00:00Z");

	@TempDir
	Path sandbox;

	Path workspace;

	@BeforeEach
	void setUp() throws IOException {
		workspace = Files.createDirectories(sandbox.resolve("ws"));
	}

	private QualityProperties limits(long maxFileBytes, Duration timeout, int maxFindings) {
		return new QualityProperties(sandbox, 100, maxFileBytes, 1_000_000, 10, timeout, maxFindings);
	}

	private PmdCodeQualityProvider provider(PmdRunner runner, QualityProperties properties) {
		return new PmdCodeQualityProvider(new WorkspaceInspector(properties), runner, properties,
				Clock.fixed(NOW, ZoneOffset.UTC));
	}

	private PmdCodeQualityProvider provider(PmdRunner runner) {
		return provider(runner, limits(10_000, Duration.ofSeconds(5), 100));
	}

	private Path write(String relative, String content) throws IOException {
		Path file = workspace.resolve(relative);
		Files.createDirectories(file.getParent());
		return Files.writeString(file, content);
	}

	private String absolute(String relative) throws IOException {
		return workspace.toRealPath().resolve(relative).toString();
	}

	private static PmdRunner reporting(List<RawViolation> violations, List<RawProcessingError> errors) {
		return files -> new RawPmdReport(violations, errors);
	}

	@Test
	void mapsViolationsToRelativeFindingsWithToolMetadata() throws IOException {
		write("a/B.java", "class B {}");
		write("a/A.java", "class A {}");
		PmdRunner runner = reporting(
				List.of(new RawViolation(absolute("a/B.java"), "UnusedLocalVariable", 3, 4, "Avoid\nunused  var")),
				List.of());

		QualityScanResult result = provider(runner).analyze(workspace);

		assertThat(result.outcome()).isEqualTo(QualityScanOutcome.SUCCESS);
		assertThat(result.failureCode()).isNull();
		assertThat(result.findings()).containsExactly(
				new QualityFinding("a/B.java", "UnusedLocalVariable", 4, 3, "Avoid unused var"));
		assertThat(result.coverage().javaFilesFound()).isEqualTo(2);
		assertThat(result.coverage().filesAnalyzed()).isEqualTo(2);
		assertThat(result.tool().name()).isEqualTo("PMD");
		assertThat(result.tool().ruleset()).isEqualTo(PmdCodeQualityProvider.RULESET);
		assertThat(result.startedAt()).isEqualTo(NOW);
		assertThat(result.finishedAt()).isEqualTo(NOW);
	}

	@Test
	void sortsFindingsByPriorityThenPathThenLine() throws IOException {
		write("B.java", "class B {}");
		write("A.java", "class A {}");
		PmdRunner runner = reporting(List.of(
				new RawViolation(absolute("B.java"), "R1", 3, 9, "m"),
				new RawViolation(absolute("A.java"), "R2", 3, 2, "m"),
				new RawViolation(absolute("B.java"), "R3", 1, 5, "m")), List.of());

		QualityScanResult result = provider(runner).analyze(workspace);

		assertThat(result.findings()).extracting(QualityFinding::ruleId).containsExactly("R3", "R2", "R1");
	}

	@Test
	void reportsUnsupportedWhenThereIsNoJavaSourceAndNeverCallsPmd() throws IOException {
		write("pom.xml", "<project/>");
		AtomicInteger calls = new AtomicInteger();
		PmdRunner runner = files -> {
			calls.incrementAndGet();
			return new RawPmdReport(List.of(), List.of());
		};

		QualityScanResult result = provider(runner).analyze(workspace);

		assertThat(result.outcome()).isEqualTo(QualityScanOutcome.UNSUPPORTED);
		assertThat(result.failureCode()).isEqualTo(PmdCodeQualityProvider.QUALITY_NO_JAVA_SOURCE);
		assertThat(result.findings()).isEmpty();
		assertThat(calls).hasValue(0);
	}

	@Test
	void processingErrorsMakeTheResultPartialInsteadOfClean() throws IOException {
		write("Good.java", "class Good {}");
		write("Broken.java", "class {");
		PmdRunner runner = reporting(List.of(), List.of(new RawProcessingError(absolute("Broken.java"))));

		QualityScanResult result = provider(runner).analyze(workspace);

		assertThat(result.outcome()).isEqualTo(QualityScanOutcome.PARTIAL);
		assertThat(result.failureCode()).isEqualTo(PmdCodeQualityProvider.QUALITY_PARTIAL_COVERAGE);
		assertThat(result.coverage().processingErrors()).isEqualTo(1);
		assertThat(result.coverage().filesAnalyzed()).isEqualTo(1);
		assertThat(result.coverage().javaFilesFound()).isEqualTo(2);
	}

	@Test
	void oversizedFilesAreSkippedAndReportedAsPartial() throws IOException {
		write("Small.java", "class Small {}");
		write("Huge.java", "class Huge {" + " ".repeat(500) + "}");

		QualityScanResult result = provider(reporting(List.of(), List.of()), limits(100, Duration.ofSeconds(5), 100))
			.analyze(workspace);

		assertThat(result.outcome()).isEqualTo(QualityScanOutcome.PARTIAL);
		assertThat(result.coverage().filesSkipped()).isEqualTo(1);
		assertThat(result.coverage().filesAnalyzed()).isEqualTo(1);
	}

	@Test
	void failsWhenEveryFileExceedsTheLimits() throws IOException {
		write("Huge.java", "class Huge {" + " ".repeat(500) + "}");

		QualityScanResult result = provider(reporting(List.of(), List.of()), limits(100, Duration.ofSeconds(5), 100))
			.analyze(workspace);

		assertThat(result.outcome()).isEqualTo(QualityScanOutcome.FAILED);
		assertThat(result.failureCode()).isEqualTo(PmdCodeQualityProvider.QUALITY_LIMITS_EXCEEDED);
	}

	@Test
	void truncatesFindingsButKeepsTheTrueTotal() throws IOException {
		write("A.java", "class A {}");
		List<RawViolation> violations = new ArrayList<>();
		for (int line = 1; line <= 5; line++) {
			violations.add(new RawViolation(absolute("A.java"), "R", 3, line, "m"));
		}

		QualityScanResult result = provider(reporting(violations, List.of()),
				limits(10_000, Duration.ofSeconds(5), 2)).analyze(workspace);

		assertThat(result.outcome()).isEqualTo(QualityScanOutcome.SUCCESS);
		assertThat(result.findings()).hasSize(2);
		assertThat(result.coverage().totalFindings()).isEqualTo(5);
		assertThat(result.coverage().majorFindings()).isEqualTo(0);
		assertThat(result.coverage().findingsTruncated()).isTrue();
	}

	@Test
	void truncatesFindingsButKeepsUncappedMajorCount() throws IOException {
		write("A.java", "class A {}");
		List<RawViolation> violations = List.of(
				new RawViolation(absolute("A.java"), "R1", 1, 1, "m1"),
				new RawViolation(absolute("A.java"), "R1", 2, 2, "m2"),
				new RawViolation(absolute("A.java"), "R1", 1, 3, "m3"),
				new RawViolation(absolute("A.java"), "R1", 2, 4, "m4"));

		QualityScanResult result = provider(reporting(violations, List.of()),
				limits(10_000, Duration.ofSeconds(5), 2)).analyze(workspace);

		assertThat(result.outcome()).isEqualTo(QualityScanOutcome.SUCCESS);
		assertThat(result.findings()).hasSize(2);
		assertThat(result.coverage().totalFindings()).isEqualTo(4);
		assertThat(result.coverage().majorFindings()).isEqualTo(4);
		assertThat(result.coverage().findingsTruncated()).isTrue();
	}

	@Test
	void toolFailuresBecomeASafeFailedResult() throws IOException {
		write("A.java", "class A {}");
		PmdRunner runner = files -> {
			throw new IllegalStateException("secret-source-fragment: class A {}");
		};

		QualityScanResult result = provider(runner).analyze(workspace);

		assertThat(result.outcome()).isEqualTo(QualityScanOutcome.FAILED);
		assertThat(result.failureCode()).isEqualTo(PmdCodeQualityProvider.QUALITY_TOOL_ERROR);
		assertThat(result.findings()).isEmpty();
		assertThat(result.toString()).doesNotContain("secret-source-fragment");
	}

	@Test
	void slowRunsTimeOutAndCapacityIsRecoveredWhenTheWorkerExits() throws IOException {
		write("A.java", "class A {}");
		AtomicInteger calls = new AtomicInteger();
		PmdRunner runner = files -> {
			if (calls.incrementAndGet() == 1) {
				Thread.sleep(5_000);
			}
			return new RawPmdReport(List.of(), List.of());
		};
		PmdCodeQualityProvider provider = provider(runner, limits(10_000, Duration.ofMillis(200), 100));

		long begin = System.nanoTime();
		QualityScanResult first = provider.analyze(workspace);
		QualityScanResult second = provider.analyze(workspace);

		assertThat(first.outcome()).isEqualTo(QualityScanOutcome.FAILED);
		assertThat(first.failureCode()).isEqualTo(PmdCodeQualityProvider.QUALITY_TIMEOUT);
		assertThat(second.outcome()).isEqualTo(QualityScanOutcome.SUCCESS);
		assertThat(Duration.ofNanos(System.nanoTime() - begin)).isLessThan(Duration.ofSeconds(3));
	}

	@Test
	void workspaceOutsideTheAllowedRootFailsWithoutRunningPmd() throws IOException {
		Path elsewhere = Files.createTempDirectory("devguard-elsewhere");
		try {
			Files.writeString(elsewhere.resolve("A.java"), "class A {}");
			AtomicInteger calls = new AtomicInteger();
			PmdRunner runner = files -> {
				calls.incrementAndGet();
				return new RawPmdReport(List.of(), List.of());
			};

			QualityScanResult result = provider(runner).analyze(elsewhere);

			assertThat(result.outcome()).isEqualTo(QualityScanOutcome.FAILED);
			assertThat(result.failureCode()).isEqualTo(PmdCodeQualityProvider.QUALITY_WORKSPACE_INVALID);
			assertThat(calls).hasValue(0);
		}
		finally {
			Files.deleteIfExists(elsewhere.resolve("A.java"));
			Files.deleteIfExists(elsewhere);
		}
	}

	@Test
	void findingsOutsideTheWorkspaceAreDroppedAndMarkTheResultPartial() throws IOException {
		write("A.java", "class A {}");
		PmdRunner runner = reporting(List.of(
				new RawViolation(sandbox.resolve("other/X.java").toString(), "R", 3, 1, "m")), List.of());

		QualityScanResult result = provider(runner).analyze(workspace);

		assertThat(result.findings()).isEmpty();
		assertThat(result.outcome()).isEqualTo(QualityScanOutcome.PARTIAL);
	}
}
