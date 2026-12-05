package com.devguard.pipeline;

import com.devguard.pipeline.PipelineException.FailureCode;
import com.devguard.project.GitHubRepository;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

/**
 * Adapter translating GitHub Actions workflow run payloads into normalized {@link PipelineEvidence}
 * strictly matched to the pinned commit SHA.
 */
public class GitHubActionsAdapter implements PipelineStatusProvider {

	private static final Pattern COMMIT_SHA = Pattern.compile("[0-9a-fA-F]{40}");
	private static final Set<String> FAILING_CONCLUSIONS = Set.of(
			"failure", "timed_out", "cancelled", "action_required", "startup_failure", "stale");

	private final GitHubHttpTransport transport;
	private final int maxWorkflowRuns;
	private final Clock clock;

	public GitHubActionsAdapter(GitHubProperties properties) {
		this(new GitHubHttpTransport(properties), properties.maxWorkflowRuns(), Clock.systemUTC());
	}

	GitHubActionsAdapter(GitHubHttpTransport transport, int maxWorkflowRuns, Clock clock) {
		this.transport = transport;
		this.maxWorkflowRuns = maxWorkflowRuns;
		this.clock = clock;
	}

	@Override
	public PipelineEvidence fetchWorkflowEvidence(GitHubRepository repository, String commitSha) {
		Instant checkedAt = clock.instant();
		if (commitSha == null || !COMMIT_SHA.matcher(commitSha).matches()) {
			return new PipelineEvidence(commitSha == null ? "" : commitSha, PipelineOutcome.FAILED,
					List.of(), "INVALID_COMMIT_SHA", "Commit SHA must be a 40-character hex hash.", checkedAt);
		}
		String sha = commitSha.toLowerCase(Locale.ROOT);
		String owner = GitHubHttpTransport.encodePathSegment(repository.owner());
		String name = GitHubHttpTransport.encodePathSegment(repository.name());
		int perPage = Math.min(maxWorkflowRuns, 100);
		String path = "/repos/" + owner + "/" + name + "/actions/runs?head_sha=" + sha + "&per_page=" + perPage;

		JsonNode root;
		try {
			root = transport.getJson(path, FailureCode.REPO_NOT_FOUND);
		}
		catch (PipelineException ex) {
			return new PipelineEvidence(sha, PipelineOutcome.FAILED, List.of(),
					ex.failureCode().name(), ex.getMessage(), checkedAt);
		}

		if (!root.isObject() || !root.path("workflow_runs").isArray()) {
			return new PipelineEvidence(sha, PipelineOutcome.FAILED, List.of(),
					FailureCode.INVALID_RESPONSE.name(), "GitHub Actions payload missing workflow_runs array.",
					checkedAt);
		}

		JsonNode runsNode = root.path("workflow_runs");
		List<WorkflowRunEvidence> matched = new ArrayList<>();
		int shaMismatches = 0;
		boolean capped = false;
		for (JsonNode run : runsNode) {
			if (!run.isObject()) {
				continue;
			}
			String runSha = text(run.path("head_sha"));
			if (runSha == null || !sha.equalsIgnoreCase(runSha)) {
				shaMismatches++;
				continue;
			}
			if (matched.size() >= maxWorkflowRuns) {
				capped = true;
				break;
			}
			matched.add(mapRun(run, sha));
		}

		if (matched.isEmpty()) {
			String reason = shaMismatches > 0
					? "Returned workflow runs did not match pinned commit " + sha + "."
					: "No GitHub Actions workflow runs found for commit " + sha + ".";
			return new PipelineEvidence(sha, PipelineOutcome.UNKNOWN, List.of(),
					"NO_WORKFLOW_RUNS", reason, checkedAt);
		}

		boolean truncated = capped || root.path("total_count").asInt(runsNode.size()) > runsNode.size();
		boolean hasIncomplete = matched.stream()
				.anyMatch(run -> !"completed".equalsIgnoreCase(run.status()));
		boolean hasFailure = matched.stream()
				.anyMatch(run -> run.conclusion() != null
						&& FAILING_CONCLUSIONS.contains(run.conclusion().toLowerCase(Locale.ROOT)));

		if (hasIncomplete) {
			PipelineOutcome outcome = hasFailure || truncated ? PipelineOutcome.PARTIAL : PipelineOutcome.UNKNOWN;
			return new PipelineEvidence(sha, outcome, matched, "WORKFLOW_IN_PROGRESS",
					"One or more workflow runs for commit " + sha + " have not completed.", checkedAt);
		}
		if (truncated) {
			return new PipelineEvidence(sha, PipelineOutcome.PARTIAL, matched, "WORKFLOW_RUNS_TRUNCATED",
					"Workflow evidence exceeded the configured display cap for commit " + sha + ".", checkedAt);
		}
		return new PipelineEvidence(sha, PipelineOutcome.SUCCESS, matched, null,
				"Collected " + matched.size() + " completed workflow run(s) for commit " + sha + ".", checkedAt);
	}

	private static WorkflowRunEvidence mapRun(JsonNode run, String sha) {
		long id = run.path("id").asLong(0L);
		String name = text(run.path("name"));
		if (name == null) {
			name = "Workflow #" + id;
		}
		String status = lowerOrDefault(text(run.path("status")), "unknown");
		String conclusion = lowerOrDefault(text(run.path("conclusion")), null);
		String runUrl = safeGitHubUrl(text(run.path("html_url")));
		Instant startedAt = parseInstant(text(run.path("run_started_at")));
		Instant completedAt = "completed".equals(status) ? parseInstant(text(run.path("updated_at"))) : null;
		return new WorkflowRunEvidence(id, name, sha, status, conclusion, runUrl, startedAt, completedAt);
	}

	private static String safeGitHubUrl(String raw) {
		if (raw == null) {
			return null;
		}
		try {
			URI uri = URI.create(raw);
			String host = uri.getHost();
			if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getUserInfo() == null && uri.getPort() == -1
					&& host != null && ("github.com".equalsIgnoreCase(host)
							|| host.toLowerCase(Locale.ROOT).endsWith(".github.com"))) {
				return uri.toString();
			}
		}
		catch (IllegalArgumentException ignored) {
		}
		return null;
	}

	private static Instant parseInstant(String value) {
		if (value == null) {
			return null;
		}
		try {
			return Instant.parse(value);
		}
		catch (RuntimeException ex) {
			return null;
		}
	}

	private static String text(JsonNode node) {
		if (!node.isString()) {
			return null;
		}
		String value = node.stringValue().trim();
		return value.isEmpty() ? null : value;
	}

	private static String lowerOrDefault(String value, String fallback) {
		return value == null ? fallback : value.toLowerCase(Locale.ROOT);
	}
}
