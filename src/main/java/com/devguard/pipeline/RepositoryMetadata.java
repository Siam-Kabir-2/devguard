package com.devguard.pipeline;

/** Canonical metadata returned by GitHub for a registered repository. */
public record RepositoryMetadata(
		String owner,
		String repository,
		String defaultBranch,
		boolean isPrivate,
		boolean archived,
		String canonicalUrl) {

	public String fullName() {
		return owner + "/" + repository;
	}
}
