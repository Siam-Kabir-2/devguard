package com.devguard.securityscan;

import java.util.List;

public record MavenDependencies(List<Declaration> declarations, boolean childModulesDeclared,
		boolean profileDependenciesDeclared) {

	public MavenDependencies {
		declarations = List.copyOf(declarations);
	}

	/** Line numbers are one-based and refer to root pom.xml. */
	public record Declaration(int line, String groupId, String artifactId, String version, String scope,
			String type, String classifier, MavenCoordinate coordinate, UnresolvedReason unresolvedReason) {
	}

	public enum UnresolvedReason {
		INVALID_DECLARATION, INVALID_COORDINATE, MISSING_VERSION, PROPERTY_VERSION, NON_EXACT_VERSION,
		UNSUPPORTED_ARTIFACT
	}
}
