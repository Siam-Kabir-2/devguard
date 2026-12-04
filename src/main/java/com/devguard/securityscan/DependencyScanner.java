package com.devguard.securityscan;

import com.devguard.securityscan.DependencyScanResult.Coverage;
import com.devguard.securityscan.DependencyScanResult.Outcome;
import com.devguard.securityscan.MavenDependencies.Declaration;
import com.devguard.securityscan.MavenPomDependencyReader.PomException;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public final class DependencyScanner {

	private static final Pattern COMMIT_SHA = Pattern.compile("(?:[0-9a-fA-F]{40}|[0-9a-fA-F]{64})");

	private final MavenPomDependencyReader pomReader;
	private final VulnerabilityProvider provider;

	public DependencyScanner(MavenPomDependencyReader pomReader, VulnerabilityProvider provider) {
		this.pomReader = pomReader;
		this.provider = provider;
	}

	public DependencyScanResult scan(Path snapshotRoot, String commitSha) {
		if (commitSha == null || !COMMIT_SHA.matcher(commitSha).matches()) {
			throw new IllegalArgumentException("The snapshot requires a full commit SHA.");
		}
		String sha = commitSha.toLowerCase(Locale.ROOT);
		MavenDependencies dependencies;
		try {
			dependencies = pomReader.read(snapshotRoot);
		}
		catch (PomException ex) {
			Outcome outcome = ex.problem() == MavenPomDependencyReader.Problem.POM_MISSING
					? Outcome.UNSUPPORTED : Outcome.FAILED;
			return new DependencyScanResult(sha, outcome, new Coverage(0, 0, 0, 0, false, false, 0),
					List.of(), List.of(), Set.of(ex.problem().name()));
		}

		Set<MavenCoordinate> coordinates = new LinkedHashSet<>();
		int unresolved = 0;
		for (Declaration declaration : dependencies.declarations()) {
			if (declaration.coordinate() != null) {
				coordinates.add(declaration.coordinate());
			}
			else {
				unresolved++;
			}
		}

		Set<String> reasons = new LinkedHashSet<>();
		if (unresolved > 0) {
			reasons.add("UNRESOLVED_DECLARATIONS");
		}
		if (dependencies.childModulesDeclared()) {
			reasons.add("CHILD_MODULES_EXCLUDED");
		}
		if (dependencies.profileDependenciesDeclared()) {
			reasons.add("PROFILE_DEPENDENCIES_EXCLUDED");
		}
		VulnerabilityProvider.Lookup lookup;
		if (coordinates.isEmpty()) {
			reasons.add("NO_ELIGIBLE_DEPENDENCIES");
			lookup = new VulnerabilityProvider.Lookup(Set.of(), List.of(), Set.of(), 0);
		}
		else {
			lookup = provider.lookup(coordinates);
		}
		lookup.problems().forEach(problem -> reasons.add(problem.name()));
		Set<MavenCoordinate> checked = lookup.checked().stream().filter(coordinates::contains).collect(Collectors.toSet());
		List<VulnerabilityFinding> findings = lookup.findings().stream()
			.filter(finding -> coordinates.contains(finding.coordinate())).toList();
		if (checked.size() < coordinates.size()) {
			reasons.add("INCOMPLETE_OSV_LOOKUPS");
		}
		Coverage coverage = new Coverage(dependencies.declarations().size(), unresolved, coordinates.size(), checked.size(),
				dependencies.childModulesDeclared(), dependencies.profileDependenciesDeclared(), lookup.withdrawnAdvisories());
		return new DependencyScanResult(sha, outcome(coverage, findings, reasons), coverage,
				dependencies.declarations(), findings, reasons);
	}

	private static Outcome outcome(Coverage coverage, List<VulnerabilityFinding> findings, Set<String> reasons) {
		if (coverage.supportedCoordinates() == 0) {
			return Outcome.UNSUPPORTED;
		}
		if (coverage.checkedCoordinates() == 0 && findings.isEmpty()) {
			return Outcome.FAILED;
		}
		return reasons.isEmpty() ? Outcome.SUCCESS : Outcome.PARTIAL;
	}
}
