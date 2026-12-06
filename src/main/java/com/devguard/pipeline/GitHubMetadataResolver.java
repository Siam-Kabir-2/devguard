package com.devguard.pipeline;

import com.devguard.pipeline.PipelineException.FailureCode;
import com.devguard.project.GitHubRepository;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

/**
 * Resolves public GitHub repository metadata and pins a branch or default ref to an immutable
 * 40-character commit SHA.
 */
final class GitHubMetadataResolver {

	private static final Pattern COMMIT_SHA = Pattern.compile("[0-9a-fA-F]{40}");

	private final GitHubHttpTransport transport;

	GitHubMetadataResolver(GitHubHttpTransport transport) {
		this.transport = transport;
	}

	RepositoryMetadata fetchMetadata(GitHubRepository repository) {
		String owner = GitHubHttpTransport.encodePathSegment(repository.owner());
		String name = GitHubHttpTransport.encodePathSegment(repository.name());
		JsonNode root = transport.getJson("/repos/" + owner + "/" + name, FailureCode.REPO_NOT_FOUND);
		if (!root.isObject()) {
			throw new PipelineException(FailureCode.INVALID_RESPONSE, "GitHub repository payload was not an object.");
		}
		boolean isPrivate = root.path("private").asBoolean(false);
		if (isPrivate) {
			throw new PipelineException(FailureCode.REPO_PRIVATE, "Private GitHub repositories are not supported.");
		}
		String defaultBranch = nonBlankText(root.path("default_branch"));
		if (defaultBranch == null) {
			throw new PipelineException(FailureCode.INVALID_RESPONSE, "GitHub repository has no default branch.");
		}
		String resolvedOwner = nonBlankText(root.path("owner").path("login"));
		String resolvedName = nonBlankText(root.path("name"));
		String finalOwner = (resolvedOwner != null ? resolvedOwner : repository.owner()).toLowerCase(Locale.ROOT);
		String finalName = (resolvedName != null ? resolvedName : repository.name()).toLowerCase(Locale.ROOT);
		boolean archived = root.path("archived").asBoolean(false);
		return new RepositoryMetadata(finalOwner, finalName, defaultBranch, false, archived,
				"https://github.com/" + finalOwner + "/" + finalName);
	}

	String resolveCommitSha(GitHubRepository repository, String branch) {
		if (branch == null || branch.isBlank()) {
			throw new PipelineException(FailureCode.BRANCH_NOT_FOUND, "Target branch cannot be blank.");
		}
		String owner = GitHubHttpTransport.encodePathSegment(repository.owner());
		String name = GitHubHttpTransport.encodePathSegment(repository.name());
		String ref = GitHubHttpTransport.encodePathSegment(branch.trim());
		byte[] payload = transport.getBytes("/repos/" + owner + "/" + name + "/commits/" + ref,
				GitHubHttpTransport.ACCEPT_SHA, FailureCode.BRANCH_NOT_FOUND);
		String raw = new String(payload, StandardCharsets.UTF_8).trim();
		if (COMMIT_SHA.matcher(raw).matches()) {
			return raw.toLowerCase(Locale.ROOT);
		}
		JsonNode commit = GitHubHttpTransport.parseJson(payload);
		if (!commit.isObject()) {
			throw new PipelineException(FailureCode.INVALID_RESPONSE, "GitHub commit payload was not an object.");
		}
		String sha = nonBlankText(commit.path("sha"));
		if (sha == null || !COMMIT_SHA.matcher(sha).matches()) {
			throw new PipelineException(FailureCode.INVALID_RESPONSE, "GitHub did not return a valid commit SHA.");
		}
		return sha.toLowerCase(Locale.ROOT);
	}

	private static String nonBlankText(JsonNode node) {
		if (!node.isString()) {
			return null;
		}
		String value = node.stringValue().trim();
		return value.isEmpty() ? null : value;
	}
}
