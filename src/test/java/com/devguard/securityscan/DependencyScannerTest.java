package com.devguard.securityscan;

import static com.devguard.securityscan.MavenPomDependencyReaderTest.dependency;
import static com.devguard.securityscan.MavenPomDependencyReaderTest.project;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devguard.securityscan.DependencyScanResult.Outcome;
import com.devguard.securityscan.VulnerabilityFinding.Level;
import com.devguard.securityscan.VulnerabilityFinding.Severity;
import com.devguard.securityscan.VulnerabilityProvider.Lookup;
import com.devguard.securityscan.VulnerabilityProvider.Problem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DependencyScannerTest {

	private static final String SHA = "a".repeat(40);
	private static final MavenCoordinate CORE = new MavenCoordinate("org.example", "core", "1.0");

	@TempDir
	Path root;

	@Test
	void deduplicatesLookupsAndKeepsBothDeclarationsAndCommitProvenance() throws Exception {
		Files.writeString(root.resolve("pom.xml"), project(dependency("core", "1.0") + dependency("core", "1.0")));
		DependencyScanner scanner = scanner(coordinates -> {
			assertThat(coordinates).containsExactly(CORE);
			return new Lookup(coordinates, List.of(), Set.of(), 0);
		});
		DependencyScanResult result = scanner.scan(root, SHA.toUpperCase(java.util.Locale.ROOT));
		assertThat(result.commitSha()).isEqualTo(SHA);
		assertThat(result.outcome()).isEqualTo(Outcome.SUCCESS);
		assertThat(result.coverage()).isEqualTo(new DependencyScanResult.Coverage(2, 0, 1, 1, false, false, 0));
		assertThat(result.declarations()).hasSize(2);
		assertThat(result.findings()).isEmpty();
	}

	@Test
	void unresolvedDeclarationsAndExcludedModulesPreventACleanOutcome() throws Exception {
		Files.writeString(root.resolve("pom.xml"), project(dependency("core", "1.0") + dependency("dynamic", "LATEST"))
			.replace("</project>", "<modules><module>child</module></modules></project>"));
		DependencyScanResult result = scanner(coordinates -> new Lookup(coordinates, List.of(), Set.of(), 0)).scan(root, SHA);
		assertThat(result.outcome()).isEqualTo(Outcome.PARTIAL);
		assertThat(result.reasonCodes()).containsExactlyInAnyOrder("UNRESOLVED_DECLARATIONS", "CHILD_MODULES_EXCLUDED");
		assertThat(result.coverage().unresolvedDeclarations()).isEqualTo(1);
	}

	@Test
	void retainsConfirmedFindingWhenItsCoordinateHasIncompleteOsvEvidence() throws Exception {
		Files.writeString(root.resolve("pom.xml"), project(dependency("core", "1.0")));
		VulnerabilityFinding finding = new VulnerabilityFinding(CORE, "OSV-TEST-1", List.of(), null,
				new Severity(Level.UNKNOWN, null, null, null, null), List.of(), List.of(), List.of(), List.of());
		DependencyScanResult result = scanner(coordinates -> new Lookup(Set.of(), List.of(finding),
				Set.of(Problem.OSV_RATE_LIMITED), 0)).scan(root, SHA);
		assertThat(result.outcome()).isEqualTo(Outcome.PARTIAL);
		assertThat(result.findings()).containsExactly(finding);
		assertThat(result.coverage().checkedCoordinates()).isZero();
		assertThat(result.reasonCodes()).contains("OSV_RATE_LIMITED", "INCOMPLETE_OSV_LOOKUPS");
	}

	@Test
	void unavailableOsvIsFailedWhenThereIsNoUsableEvidence() throws Exception {
		Files.writeString(root.resolve("pom.xml"), project(dependency("core", "1.0")));
		DependencyScanResult result = scanner(coordinates -> new Lookup(Set.of(), List.of(), Set.of(Problem.OSV_TIMEOUT), 0))
			.scan(root, SHA);
		assertThat(result.outcome()).isEqualTo(Outcome.FAILED);
		assertThat(result.reasonCodes()).contains("OSV_TIMEOUT", "INCOMPLETE_OSV_LOOKUPS");
	}

	@Test
	void missingOrUnsupportedPomDoesNotContactTheProvider() throws Exception {
		DependencyScanner scanner = scanner(DependencyScannerTest::unexpectedLookup);
		assertThat(scanner.scan(root, SHA).outcome()).isEqualTo(Outcome.UNSUPPORTED);
		Files.writeString(root.resolve("pom.xml"), project(dependency("core", "[1,2)")));
		DependencyScanResult result = scanner.scan(root, SHA);
		assertThat(result.outcome()).isEqualTo(Outcome.UNSUPPORTED);
		assertThat(result.reasonCodes()).contains("UNRESOLVED_DECLARATIONS", "NO_ELIGIBLE_DEPENDENCIES");
		Files.writeString(root.resolve("pom.xml"), project(""));
		assertThat(scanner.scan(root, SHA).reasonCodes()).containsExactly("NO_ELIGIBLE_DEPENDENCIES");
	}

	@Test
	void malformedPomAndInvalidCommitDoNotContactTheProvider() throws Exception {
		Files.writeString(root.resolve("pom.xml"), "<project>");
		DependencyScanner scanner = scanner(DependencyScannerTest::unexpectedLookup);
		assertThat(scanner.scan(root, SHA).outcome()).isEqualTo(Outcome.FAILED);
		assertThatThrownBy(() -> scanner.scan(root, "main")).isInstanceOf(IllegalArgumentException.class);
	}

	private static Lookup unexpectedLookup(Set<MavenCoordinate> coordinates) {
		throw new AssertionError("Unexpected OSV lookup");
	}

	private static DependencyScanner scanner(VulnerabilityProvider provider) {
		return new DependencyScanner(new MavenPomDependencyReader(), provider);
	}
}
