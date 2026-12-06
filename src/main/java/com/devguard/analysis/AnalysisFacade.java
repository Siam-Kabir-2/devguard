package com.devguard.analysis;

import com.devguard.config.ConditionalOnPersistence;
import com.devguard.pipeline.PipelineException;
import com.devguard.pipeline.RepositorySnapshot;
import com.devguard.pipeline.RepositorySnapshotProvider;
import com.devguard.policy.PolicyEvaluationInput;
import com.devguard.policy.PolicyService;
import com.devguard.policy.PolicySnapshot;
import com.devguard.policy.ReleaseAssessment;
import com.devguard.policy.ReleasePolicyEvaluator;
import com.devguard.project.GitHubRepository;
import com.devguard.project.ProjectAccess;
import com.devguard.project.ProjectActor;
import com.devguard.project.ProjectNotFoundException;
import com.devguard.project.ProjectService;
import com.devguard.project.RepositoryUrlParser;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Facade coordinating project authorization, policy snapshotting, bounded async scan execution,
 * strategy orchestration (#8, #6, #7), release gate evaluation (#9), and safe workspace cleanup.
 */
@Service
@Profile("!starter")
@ConditionalOnPersistence
public class AnalysisFacade {

	public static final int MAX_PAGE_SIZE = 50;

	private static final Logger log = LoggerFactory.getLogger(AnalysisFacade.class);

	private final ProjectService projectService;
	private final PolicyService policyService;
	private final AnalysisPersistenceService persistence;
	private final AnalysisRunRepository runs;
	private final RepositorySnapshotProvider snapshotProvider;
	private final List<AnalysisStrategy> strategies;
	private final ReleasePolicyEvaluator evaluator;
	private final TaskExecutor executor;

	public AnalysisFacade(ProjectService projectService, PolicyService policyService,
			AnalysisPersistenceService persistence, AnalysisRunRepository runs,
			RepositorySnapshotProvider snapshotProvider, List<AnalysisStrategy> strategies,
			ReleasePolicyEvaluator evaluator, @Qualifier("analysisTaskExecutor") TaskExecutor executor) {
		this.projectService = projectService;
		this.policyService = policyService;
		this.persistence = persistence;
		this.runs = runs;
		this.snapshotProvider = snapshotProvider;
		this.strategies = strategies.stream()
				.sorted(Comparator.comparing(AnalysisStrategy::scanType))
				.toList();
		this.evaluator = evaluator;
		this.executor = executor;
	}

	public AnalysisRun requestAnalysis(ProjectActor actor, long projectId, String branch) {
		ProjectAccess access = projectService.resolveAccess(actor, projectId);
		if (!access.canManage()) {
			throw new AnalysisException(HttpStatus.FORBIDDEN, "ANALYSIS_FORBIDDEN",
					"You do not have permission to run scans for this project.");
		}
		if (access.archived()) {
			throw new AnalysisException(HttpStatus.CONFLICT, "PROJECT_ARCHIVED",
					"Archived projects cannot start new analysis runs.");
		}
		GitHubRepository repository = RepositoryUrlParser.parse(access.repositoryUrl());
		PolicySnapshot policy = PolicySnapshot.from(policyService.resolveEffectivePolicy(access.projectId()));
		AnalysisRun queued = persistence.createQueuedRun(access.projectId(), actor.userId(), policy);
		String safeBranch = branch == null || branch.isBlank() ? null : branch.trim();
		try {
			executor.execute(() -> executeRun(queued.getId(), actor.userId(), access.projectId(),
					repository, safeBranch, policy));
		}
		catch (TaskRejectedException ex) {
			persistence.failRun(queued.getId(), "ANALYSIS_CAPACITY_EXCEEDED",
					"Too many scans are queued right now.");
			throw new AnalysisException(HttpStatus.TOO_MANY_REQUESTS, "ANALYSIS_CAPACITY_EXCEEDED",
					"Too many scans are queued right now.");
		}
		return queued;
	}

	public AnalysisRun getAnalysis(ProjectActor actor, long analysisId) {
		AnalysisRun run = runs.findById(analysisId)
				.orElseThrow(AnalysisFacade::analysisNotFound);
		try {
			projectService.resolveAccess(actor, run.getProjectId());
		}
		catch (ProjectNotFoundException ex) {
			throw analysisNotFound();
		}
		return run;
	}

	private static AnalysisException analysisNotFound() {
		return new AnalysisException(HttpStatus.NOT_FOUND, "ANALYSIS_NOT_FOUND", "Analysis run not found.");
	}

	public Page<AnalysisRun> listProjectAnalyses(ProjectActor actor, long projectId, int page, int size) {
		ProjectAccess access = projectService.resolveAccess(actor, projectId);
		int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
		return runs.findByProjectIdOrderByRequestedAtDescIdDesc(
				access.projectId(), PageRequest.of(Math.max(page, 0), safeSize));
	}

	public void executeRun(long runId, long actorId, long projectId, GitHubRepository repository,
			String branch, PolicySnapshot policy) {
		String correlationId = UUID.randomUUID().toString();
		persistence.markRunning(runId);
		try (RepositorySnapshot snapshot = snapshotProvider.fetchSnapshot(repository, branch)) {
			persistence.recordCommitSha(runId, snapshot.commitSha());
			ScanContext context = new ScanContext(
					runId,
					projectId,
					actorId,
					repository,
					snapshot.branch(),
					snapshot.commitSha(),
					snapshot.workspaceRoot(),
					policy,
					correlationId);
			List<AnalysisResult> results = new ArrayList<>(strategies.size());
			for (AnalysisStrategy strategy : strategies) {
				results.add(strategy.execute(context));
			}
			PolicyEvaluationInput input = toEvaluationInput(results);
			ReleaseAssessment assessment = evaluator.evaluate(policy, input);
			persistence.completeRun(runId, results, assessment);
		}
		catch (PipelineException ex) {
			log.warn("Analysis run {} failed during snapshot preparation [{}]: {}",
					runId, correlationId, ex.failureCode());
			persistence.failRun(runId, ex.failureCode().name(), ex.getMessage());
		}
		catch (Exception ex) {
			log.error("Unexpected failure during analysis run {} [{}]", runId, correlationId, ex);
			persistence.failRun(runId, "ANALYSIS_ERROR", "Analysis could not be completed.");
		}
	}

	static PolicyEvaluationInput toEvaluationInput(List<AnalysisResult> results) {
		Map<ScanType, AnalysisResult> byType = results.stream()
				.collect(Collectors.toMap(AnalysisResult::scanType, Function.identity(), (a, b) -> a));

		AnalysisResult dep = byType.get(ScanType.DEPENDENCY);
		boolean depComplete = dep != null && dep.outcome() == ScanOutcome.SUCCESS;
		int critical = dep != null ? dep.criticalVulnerabilityCount() : 0;
		int high = dep != null ? dep.highVulnerabilityCount() : 0;
		int unknownSev = dep != null ? dep.unknownSeverityCount() : 0;
		String depReason = dep != null ? dep.note() : "Dependency scan was not executed.";

		AnalysisResult qual = byType.get(ScanType.QUALITY);
		boolean qualComplete = qual != null && qual.outcome() == ScanOutcome.SUCCESS;
		int majorQual = qual != null ? qual.majorQualityCount() : 0;
		int totalQual = qual != null ? qual.totalCount() : 0;
		String qualReason = qual != null ? qual.note() : "Code quality scan was not executed.";

		AnalysisResult pipe = byType.get(ScanType.PIPELINE);
		boolean pipeComplete = pipe != null && pipe.outcome() == ScanOutcome.SUCCESS;
		boolean anyFail = pipe != null && pipe.anyWorkflowFailed();
		int okRuns = pipe != null ? pipe.completedSuccessfulWorkflows() : 0;
		String pipeReason = pipe != null ? pipe.note() : "Workflow evidence was not collected.";

		return new PolicyEvaluationInput(
				depComplete, critical, high, unknownSev, depReason,
				qualComplete, majorQual, totalQual, qualReason,
				pipeComplete, anyFail, okRuns, pipeReason);
	}
}
