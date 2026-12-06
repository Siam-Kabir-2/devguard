package com.devguard.securityscan;

import com.devguard.securityscan.MavenDependencies.Declaration;
import java.util.List;
import java.util.Set;

/** Issue #8 evidence ready for adaptation to the shared analysis result contract. */
public record DependencyScanResult(String commitSha, Outcome outcome, Coverage coverage, List<Declaration> declarations,
		List<VulnerabilityFinding> findings, Set<String> reasonCodes) {

	public DependencyScanResult {
		declarations = List.copyOf(declarations);
		findings = List.copyOf(findings);
		reasonCodes = Set.copyOf(reasonCodes);
	}

	public enum Outcome {
		SUCCESS, PARTIAL, UNSUPPORTED, FAILED
	}

	public record Coverage(int directDeclarations, int unresolvedDeclarations, int supportedCoordinates,
			int checkedCoordinates, boolean childModulesExcluded, boolean profileDependenciesExcluded,
			int withdrawnAdvisories) {
	}
}
