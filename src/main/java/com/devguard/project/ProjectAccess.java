package com.devguard.project;

/**
 * What an actor may do with one project. Analysis and report code call
 * {@link ProjectService#resolveAccess} instead of reading project tables directly.
 */
public record ProjectAccess(long projectId, long ownerId, String repositoryUrl, boolean archived,
		boolean canManage) {
}
