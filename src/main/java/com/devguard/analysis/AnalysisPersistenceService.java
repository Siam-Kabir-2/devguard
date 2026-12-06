package com.devguard.analysis;

import com.devguard.analysis.AnalysisResult.VulnerabilityItem;
import com.devguard.config.ConditionalOnPersistence;
import com.devguard.pipeline.WorkflowRunEvidence;
import com.devguard.policy.PolicySnapshot;
import com.devguard.policy.ReleaseAssessment;
import com.devguard.qualityscan.QualityFinding;
import com.devguard.report.ReleaseGateResultEntity;
import com.devguard.report.ReleaseGateResultRepository;
import com.devguard.report.ReleaseReportEntity;
import com.devguard.report.ReleaseReportRepository;
import com.devguard.reportview.GateResult;
import com.devguard.reportview.ScanStatus;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Short-transaction persistence service for analysis lifecycle transitions, normalized findings, and
 * immutable release reports. External I/O and PMD never execute inside these transactions.
 */
@Service
@Profile("!starter")
@ConditionalOnPersistence
public class AnalysisPersistenceService {

	private final AnalysisRunRepository runs;
	private final ScanResultRepository scanResults;
	private final VulnerabilityFindingRepository vulnerabilities;
	private final QualityFindingRepository qualityFindings;
	private final PipelineRunRepository pipelineRuns;
	private final ReleaseReportRepository reports;
	private final ReleaseGateResultRepository gateResults;
	private final ApplicationEventPublisher events;
	private final Clock clock;

	@Autowired
	public AnalysisPersistenceService(AnalysisRunRepository runs, ScanResultRepository scanResults,
			VulnerabilityFindingRepository vulnerabilities, QualityFindingRepository qualityFindings,
			PipelineRunRepository pipelineRuns, ReleaseReportRepository reports,
			ReleaseGateResultRepository gateResults, ApplicationEventPublisher events) {
		this(runs, scanResults, vulnerabilities, qualityFindings, pipelineRuns, reports, gateResults,
				events, Clock.systemUTC());
	}

	AnalysisPersistenceService(AnalysisRunRepository runs, ScanResultRepository scanResults,
			VulnerabilityFindingRepository vulnerabilities, QualityFindingRepository qualityFindings,
			PipelineRunRepository pipelineRuns, ReleaseReportRepository reports,
			ReleaseGateResultRepository gateResults, ApplicationEventPublisher events, Clock clock) {
		this.runs = runs;
		this.scanResults = scanResults;
		this.vulnerabilities = vulnerabilities;
		this.qualityFindings = qualityFindings;
		this.pipelineRuns = pipelineRuns;
		this.reports = reports;
		this.gateResults = gateResults;
		this.events = events;
		this.clock = clock;
	}

	@Transactional
	public AnalysisRun createQueuedRun(long projectId, long actorId, PolicySnapshot policy) {
		if (runs.existsByProjectIdAndStatusIn(projectId, List.of(ScanStatus.QUEUED, ScanStatus.RUNNING))) {
			throw new AnalysisException(HttpStatus.CONFLICT, "ANALYSIS_ALREADY_ACTIVE",
					"A scan is already queued or running for this project.");
		}
		AnalysisRun run = new AnalysisRun(
				projectId,
				actorId,
				policy.policyId(),
				policy.label(),
				policy.maxCriticalVulnerabilities(),
				policy.maxHighVulnerabilities(),
				policy.maxMajorQualityIssues(),
				policy.maxTotalQualityIssues(),
				policy.requireSuccessfulCi(),
				clock.instant());
		try {
			return runs.saveAndFlush(run);
		}
		catch (DataIntegrityViolationException ex) {
			throw new AnalysisException(HttpStatus.CONFLICT, "ANALYSIS_ALREADY_ACTIVE",
					"A scan is already queued or running for this project.");
		}
	}

	@Transactional
	public void markRunning(long runId) {
		runs.findById(runId).ifPresent(run -> run.markRunning(clock.instant()));
	}

	@Transactional
	public void recordCommitSha(long runId, String commitSha) {
		runs.findById(runId).ifPresent(run -> run.assignCommitSha(commitSha));
	}

	@Transactional
	public void completeRun(long runId, List<AnalysisResult> results, ReleaseAssessment assessment) {
		AnalysisRun run = runs.findById(runId)
				.orElseThrow(() -> new AnalysisException(HttpStatus.NOT_FOUND, "ANALYSIS_NOT_FOUND",
						"Analysis run not found."));
		Instant now = clock.instant();
		for (AnalysisResult result : results) {
			persistScanResult(runId, result, now);
		}
		ReleaseReportEntity report = reports.saveAndFlush(
				new ReleaseReportEntity(runId, assessment.decision(), now));
		List<GateResult> gates = assessment.gates();
		for (int i = 0; i < gates.size(); i++) {
			GateResult gate = gates.get(i);
			gateResults.save(new ReleaseGateResultEntity(
					report.getId(),
					i + 1,
					truncate(gate.id(), 64),
					truncate(gate.label(), 120),
					gate.status(),
					truncate(gate.reason(), 300)));
		}

		boolean allRequiredComplete = isRequiredEvidenceComplete(results, run.isRequireSuccessfulCi());
		ScanStatus terminal = allRequiredComplete ? ScanStatus.COMPLETED : ScanStatus.PARTIAL;
		run.finish(terminal, null, null, now);
		events.publishEvent(new AnalysisCompletedEvent(
				runId, run.getProjectId(), run.getRequestedBy(), terminal, assessment.decision(), null, now));
	}

	private static boolean isRequiredEvidenceComplete(List<AnalysisResult> results, boolean ciRequired) {
		Map<ScanType, ScanOutcome> outcomes = results.stream()
				.collect(Collectors.toMap(AnalysisResult::scanType, AnalysisResult::outcome, (a, b) -> a));
		if (outcomes.get(ScanType.DEPENDENCY) != ScanOutcome.SUCCESS
				|| outcomes.get(ScanType.QUALITY) != ScanOutcome.SUCCESS) {
			return false;
		}
		return !ciRequired || outcomes.get(ScanType.PIPELINE) == ScanOutcome.SUCCESS;
	}

	@Transactional
	public void failRun(long runId, String failureCode, String failureMessage) {
		runs.findById(runId).ifPresent(run -> {
			Instant now = clock.instant();
			String safeCode = truncate(failureCode, 64);
			String safeMsg = truncate(failureMessage, 300);
			run.finish(ScanStatus.FAILED, safeCode, safeMsg, now);
			events.publishEvent(new AnalysisCompletedEvent(
					runId, run.getProjectId(), run.getRequestedBy(), ScanStatus.FAILED, null, safeCode, now));
		});
	}

	@Transactional
	public int recoverStaleRuns() {
		List<AnalysisRun> stale = runs.findByStatusIn(List.of(ScanStatus.QUEUED, ScanStatus.RUNNING));
		if (stale.isEmpty()) {
			return 0;
		}
		Instant now = clock.instant();
		for (AnalysisRun run : stale) {
			run.finish(ScanStatus.FAILED, "SERVER_RESTARTED",
					"The server restarted before this scan finished.", now);
		}
		return stale.size();
	}

	private void persistScanResult(long runId, AnalysisResult result, Instant now) {
		Instant completedAt = result.completedAt() != null ? result.completedAt() : now;
		ScanResultEntity saved = scanResults.saveAndFlush(new ScanResultEntity(
				runId,
				result.scanType(),
				result.outcome(),
				truncate(result.toolName(), 64),
				truncate(result.toolVersion(), 64),
				result.totalCount(),
				truncate(result.note(), 300),
				truncate(result.coverageSummary(), 400),
				truncate(result.failureCode(), 64),
				result.startedAt(),
				completedAt));
		long scanId = saved.getId();
		for (VulnerabilityItem item : result.vulnerabilities()) {
			vulnerabilities.save(new VulnerabilityFindingEntity(
					scanId,
					truncate(item.packageName(), 255),
					truncate(item.packageVersion(), 120),
					truncate(item.advisoryId(), 80),
					truncate(item.severity(), 16),
					item.cvssScore(),
					truncate(item.summary(), 500),
					truncate(item.fixedVersions(), 300),
					truncate(item.referenceUrl(), 500)));
		}
		for (QualityFinding finding : result.qualityFindings()) {
			qualityFindings.save(new QualityFindingEntity(
					scanId,
					truncate(finding.path(), 500),
					truncate(finding.ruleId(), 120),
					finding.line(),
					finding.priority(),
					truncate(finding.message(), 300)));
		}
		for (WorkflowRunEvidence wf : result.workflowRuns()) {
			pipelineRuns.save(new PipelineRunEntity(
					scanId,
					wf.providerRunId(),
					truncate(wf.workflowName(), 160),
					truncate(wf.headSha(), 40),
					truncate(wf.status(), 32),
					truncate(wf.conclusion(), 32),
					truncate(wf.runUrl(), 500),
					wf.startedAt(),
					wf.completedAt()));
		}
	}

	private static String truncate(String value, int max) {
		if (value == null) {
			return null;
		}
		return value.length() <= max ? value : value.substring(0, max);
	}
}
