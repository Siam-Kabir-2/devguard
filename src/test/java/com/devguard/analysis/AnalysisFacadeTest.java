package com.devguard.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

import com.devguard.pipeline.PipelineException;
import com.devguard.pipeline.PipelineException.FailureCode;
import com.devguard.pipeline.RepositorySnapshot;
import com.devguard.pipeline.RepositorySnapshotProvider;
import com.devguard.policy.PolicyService;
import com.devguard.policy.PolicySnapshot;
import com.devguard.policy.ReleaseAssessment;
import com.devguard.policy.ReleasePolicy;
import com.devguard.policy.ReleasePolicyEvaluator;
import com.devguard.project.GitHubRepository;
import com.devguard.project.ProjectAccess;
import com.devguard.project.ProjectActor;
import com.devguard.project.ProjectService;
import com.devguard.reportview.Decision;
import com.devguard.reportview.ScanStatus;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class AnalysisFacadeTest {

	private static final String SHA = "0123456789abcdef0123456789abcdef01234567";
	private static final Instant NOW = Instant.parse("2026-12-06T00:00:00Z");
	private static final ProjectActor SELLER = new ProjectActor(7L, Set.of("SELLER"));
	private static final ProjectActor BUYER = new ProjectActor(9L, Set.of("BUYER"));

	@TempDir
	Path tempDir;

	@Mock
	private ProjectService projectService;

	@Mock
	private PolicyService policyService;

	@Mock
	private AnalysisPersistenceService persistence;

	@Mock
	private AnalysisRunRepository runs;

	@Mock
	private RepositorySnapshotProvider snapshotProvider;

	@Mock
	private AuditEventRepository auditEvents;

	@Test
	void rejectsNonManagerArchivedProjectAndExecutorSaturation() {
		AnalysisFacade facade = new AnalysisFacade(
				projectService, policyService, persistence, runs, snapshotProvider,
				List.of(), new ReleasePolicyEvaluator(), task -> {
					throw new TaskRejectedException("Queue full");
				});

		given(projectService.resolveAccess(BUYER, 1L))
				.willReturn(new ProjectAccess(1L, 7L, "https://github.com/octo/demo", false, false));
		assertThatThrownBy(() -> facade.requestAnalysis(BUYER, 1L, null))
				.isInstanceOf(AnalysisException.class)
				.extracting("status")
				.isEqualTo(HttpStatus.FORBIDDEN);

		given(projectService.resolveAccess(SELLER, 1L))
				.willReturn(new ProjectAccess(1L, 7L, "https://github.com/octo/demo", true, true));
		assertThatThrownBy(() -> facade.requestAnalysis(SELLER, 1L, null))
				.isInstanceOf(AnalysisException.class)
				.extracting("code")
				.isEqualTo("PROJECT_ARCHIVED");

		given(projectService.resolveAccess(SELLER, 1L))
				.willReturn(new ProjectAccess(1L, 7L, "https://github.com/octo/demo", false, true));
		ReleasePolicy policy = new ReleasePolicy("Default", 1, 0, 2, 5, 10, true, true, true, null, NOW);
		ReflectionTestUtils.setField(policy, "id", 1L);
		given(policyService.resolveEffectivePolicy(1L)).willReturn(policy);
		AnalysisRun queued = new AnalysisRun(1L, 7L, 1L, "Default v1", 0, 2, 5, 10, true, NOW);
		ReflectionTestUtils.setField(queued, "id", 55L);
		given(persistence.createQueuedRun(eq(1L), eq(7L), any(PolicySnapshot.class))).willReturn(queued);

		assertThatThrownBy(() -> facade.requestAnalysis(SELLER, 1L, null))
				.isInstanceOf(AnalysisException.class)
				.extracting("status")
				.isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
		verify(persistence).failRun(eq(55L), eq("ANALYSIS_CAPACITY_EXCEEDED"), any());
	}

	@Test
	void executesPluggedStrategiesEvaluatesDecisionAndAlwaysCleansWorkspace() throws Exception {
		Path workspace = Files.createDirectory(tempDir.resolve("snap-1"));
		Files.writeString(workspace.resolve("pom.xml"), "<project/>");
		RepositorySnapshot snapshot = new RepositorySnapshot("octo", "demo", "main", SHA, workspace, 1, 10);
		given(snapshotProvider.fetchSnapshot(new GitHubRepository("octo", "demo"), null)).willReturn(snapshot);

		AnalysisStrategy dep = fakeStrategy(ScanType.DEPENDENCY, ScanOutcome.SUCCESS);
		AnalysisStrategy qual = fakeStrategy(ScanType.QUALITY, ScanOutcome.SUCCESS);
		AnalysisStrategy pipe = new AnalysisStrategy() {
			@Override
			public ScanType scanType() {
				return ScanType.PIPELINE;
			}

			@Override
			public AnalysisResult execute(ScanContext ctx) {
				return new AnalysisResult(
						ScanType.PIPELINE, ScanOutcome.SUCCESS, "CI", "1", 1, "ok", "1 run", null,
						NOW, NOW, List.of(), List.of(),
						List.of(new com.devguard.pipeline.WorkflowRunEvidence(
								1L, "CI", SHA, "completed", "success",
								"https://github.com/octo/demo/actions/runs/1", NOW, NOW)));
			}
		};

		TaskExecutor direct = Runnable::run;
		AnalysisFacade facade = new AnalysisFacade(
				projectService, policyService, persistence, runs, snapshotProvider,
				List.of(dep, qual, pipe), new ReleasePolicyEvaluator(), direct);

		PolicySnapshot policy = new PolicySnapshot(1L, "Default v1", 0, 2, 5, 10, true);
		facade.executeRun(99L, 7L, 1L, new GitHubRepository("octo", "demo"), null, policy);

		verify(persistence).markRunning(99L);
		verify(persistence).recordCommitSha(99L, SHA);
		verify(persistence).completeRun(eq(99L), any(),
				eq(new ReleaseAssessment(Decision.READY,
						new ReleasePolicyEvaluator().evaluate(policy,
								new com.devguard.policy.PolicyEvaluationInput(
										true, 0, 0, 0, null,
										true, 0, 0, null,
										true, false, 1, null)).gates())));
		assertThat(Files.exists(workspace)).isFalse();
	}

	@Test
	void cleansUpSnapshotEvenWhenStrategyThrowsAndMapsPipelineFailure() throws Exception {
		Path workspace = Files.createDirectory(tempDir.resolve("snap-err"));
		RepositorySnapshot snapshot = new RepositorySnapshot("octo", "demo", "main", SHA, workspace, 0, 0);
		given(snapshotProvider.fetchSnapshot(new GitHubRepository("octo", "demo"), null)).willReturn(snapshot);

		AnalysisStrategy exploding = new AnalysisStrategy() {
			@Override
			public ScanType scanType() {
				return ScanType.DEPENDENCY;
			}

			@Override
			public AnalysisResult execute(ScanContext context) {
				throw new IllegalStateException("Unexpected crash");
			}
		};
		AnalysisFacade facade = new AnalysisFacade(
				projectService, policyService, persistence, runs, snapshotProvider,
				List.of(exploding), new ReleasePolicyEvaluator(), Runnable::run);

		facade.executeRun(77L, 7L, 1L, new GitHubRepository("octo", "demo"), null,
				new PolicySnapshot(1L, "Default v1", 0, 2, 5, 10, true));

		verify(persistence).failRun(eq(77L), eq("ANALYSIS_ERROR"), any());
		assertThat(Files.exists(workspace)).isFalse();

		given(snapshotProvider.fetchSnapshot(new GitHubRepository("octo", "demo"), "main"))
				.willThrow(new PipelineException(FailureCode.REPO_PRIVATE, "Private repository"));
		facade.executeRun(78L, 7L, 1L, new GitHubRepository("octo", "demo"), "main",
				new PolicySnapshot(1L, "Default v1", 0, 2, 5, 10, true));
		verify(persistence).failRun(78L, "REPO_PRIVATE", "Private repository");
	}

	@Test
	void auditObserverSwallowsPersistenceFailuresWithoutPropagating() {
		doThrow(new RuntimeException("DB hiccup")).when(auditEvents).save(any(AuditEvent.class));
		AuditEventListener listener = new AuditEventListener(auditEvents);

		assertThatCode(() -> listener.onAnalysisCompleted(
				new AnalysisCompletedEvent(1L, 2L, 3L, ScanStatus.COMPLETED, Decision.READY, null, NOW)))
				.doesNotThrowAnyException();
	}

	private static AnalysisStrategy fakeStrategy(ScanType type, ScanOutcome outcome) {
		return new AnalysisStrategy() {
			@Override
			public ScanType scanType() {
				return type;
			}

			@Override
			public AnalysisResult execute(ScanContext context) {
				return new AnalysisResult(type, outcome, type.name(), "1", 0, "ok", "complete", null,
						NOW, NOW, List.of(), List.of(), List.of());
			}
		};
	}
}
