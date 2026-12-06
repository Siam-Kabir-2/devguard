package com.devguard.report;

import com.devguard.analysis.AnalysisRun;
import com.devguard.analysis.AnalysisRunRepository;
import com.devguard.analysis.AnalysisRunRepository.VisibleAnalysis;
import com.devguard.analysis.PipelineRunRepository;
import com.devguard.analysis.QualityFindingRepository;
import com.devguard.analysis.QualityFindingRepository.FindingCounts;
import com.devguard.analysis.ScanOutcome;
import com.devguard.analysis.ScanResultEntity;
import com.devguard.analysis.ScanResultRepository;
import com.devguard.analysis.ScanType;
import com.devguard.analysis.VulnerabilityFindingRepository;
import com.devguard.config.ConditionalOnPersistence;
import com.devguard.project.Project;
import com.devguard.project.ProjectAccess;
import com.devguard.project.ProjectActor;
import com.devguard.project.ProjectNotFoundException;
import com.devguard.project.ProjectService;
import com.devguard.qualityscan.QualityFinding;
import com.devguard.reportview.AnalysisSummary;
import com.devguard.reportview.Decision;
import com.devguard.reportview.EvidenceSection;
import com.devguard.reportview.GateResult;
import com.devguard.reportview.ProjectScans;
import com.devguard.reportview.QualitySummary;
import com.devguard.reportview.ReportView;
import com.devguard.reportview.ReportViewSource;
import com.devguard.reportview.ScanPage;
import com.devguard.reportview.VulnerabilityView;
import com.devguard.reportview.WorkflowRunView;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Primary PostgreSQL-backed {@link ReportViewSource} powering the dashboard, project scan history,
 * and report detail views while preserving {@link com.devguard.project.ProjectService} access rules.
 */
@Component
@Primary
@Profile("!starter & !fixtures")
@ConditionalOnPersistence
public class DatabaseReportViewSource implements ReportViewSource {

	private final AnalysisRunRepository runs;
	private final ScanResultRepository scanResults;
	private final VulnerabilityFindingRepository vulnerabilities;
	private final QualityFindingRepository qualityFindings;
	private final PipelineRunRepository pipelineRuns;
	private final ReleaseReportRepository reports;
	private final ReleaseGateResultRepository gateResults;
	private final ProjectService projectService;

	public DatabaseReportViewSource(AnalysisRunRepository runs, ScanResultRepository scanResults,
			VulnerabilityFindingRepository vulnerabilities, QualityFindingRepository qualityFindings,
			PipelineRunRepository pipelineRuns, ReleaseReportRepository reports,
			ReleaseGateResultRepository gateResults, ProjectService projectService) {
		this.runs = runs;
		this.scanResults = scanResults;
		this.vulnerabilities = vulnerabilities;
		this.qualityFindings = qualityFindings;
		this.pipelineRuns = pipelineRuns;
		this.reports = reports;
		this.gateResults = gateResults;
		this.projectService = projectService;
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<ReportView> findReport(ProjectActor actor, long analysisId) {
		Optional<AnalysisRun> runOpt = runs.findById(analysisId);
		if (runOpt.isEmpty()) {
			return Optional.empty();
		}
		AnalysisRun run = runOpt.get();
		Project project;
		ProjectAccess access;
		try {
			project = projectService.get(actor, run.getProjectId());
			access = projectService.resolveAccess(actor, run.getProjectId());
		}
		catch (ProjectNotFoundException ex) {
			return Optional.empty();
		}

		Optional<ReleaseReportEntity> reportOpt = reports.findByAnalysisRunId(run.getId());
		List<GateResult> gates = reportOpt
				.map(report -> gateResults.findByReleaseReportIdOrderByGateOrderAsc(report.getId()).stream()
						.map(g -> new GateResult(g.getGateId(), g.getLabel(), g.getStatus(), g.getReason()))
						.toList())
				.orElse(List.of());
		Decision decision = reportOpt.map(ReleaseReportEntity::getDecision).orElse(null);

		Map<ScanType, ScanResultEntity> byType = scanResults.findByAnalysisRunIdOrderByIdAsc(run.getId()).stream()
				.collect(Collectors.toMap(ScanResultEntity::getScanType, Function.identity(), (a, b) -> a));

		EvidenceSection<VulnerabilityView> vulnSection = toSection(byType.get(ScanType.DEPENDENCY),
				"Dependency results are not available.",
				scan -> vulnerabilities.findByScanResultIdOrderByIdAsc(scan.getId()).stream()
						.map(ReportService::toVulnerabilityView)
						.toList());

		EvidenceSection<QualityFinding> qualitySection = toSection(byType.get(ScanType.QUALITY),
				"Code quality results are not available.",
				scan -> qualityFindings.findByScanResultIdOrderByPriorityAscIdAsc(scan.getId()).stream()
						.map(ReportService::toQualityFinding)
						.toList());

		EvidenceSection<WorkflowRunView> workflowSection = toSection(byType.get(ScanType.PIPELINE),
				"Workflow evidence is not available.",
				scan -> pipelineRuns.findByScanResultIdOrderByIdAsc(scan.getId()).stream()
						.map(ReportService::toWorkflowRunView)
						.toList());

		boolean canStartScan = access.canManage() && !project.isArchived();
		return Optional.of(new ReportView(
				run.getId(),
				project.getId(),
				project.getDisplayName(),
				access.repositoryUrl(),
				run.getStatus(),
				decision,
				run.getCommitSha(),
				run.getPolicyLabel(),
				run.getRequestedAt(),
				run.getFinishedAt(),
				run.getFailureMessage(),
				canStartScan,
				run.isRequireSuccessfulCi(),
				gates,
				vulnSection,
				qualitySection,
				workflowSection));
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<ProjectScans> findProjectScans(ProjectActor actor, long projectId, int page, int size) {
		Project project;
		ProjectAccess access;
		try {
			project = projectService.get(actor, projectId);
			access = projectService.resolveAccess(actor, projectId);
		}
		catch (ProjectNotFoundException ex) {
			return Optional.empty();
		}
		int safePage = Math.max(page, 0);
		int safeSize = Math.min(Math.max(size, 1), 50);
		Page<AnalysisRun> runPage = runs.findByProjectIdOrderByRequestedAtDescIdDesc(
				project.getId(), PageRequest.of(safePage, safeSize));
		Map<Long, Decision> decisions = decisionMap(runPage.getContent());
		List<AnalysisSummary> summaries = runPage.getContent().stream()
				.map(run -> new AnalysisSummary(
						run.getId(),
						project.getId(),
						project.getDisplayName(),
						run.getStatus(),
						decisions.get(run.getId()),
						run.getCommitSha(),
						run.getRequestedAt(),
						run.getFinishedAt()))
				.toList();
		boolean canStart = access.canManage() && !project.isArchived();
		return Optional.of(new ProjectScans(
				project.getId(),
				project.getDisplayName(),
				project.isArchived(),
				canStart,
				new ScanPage(summaries, runPage.getNumber(), runPage.getSize(), runPage.getTotalElements())));
	}

	@Override
	@Transactional(readOnly = true)
	public List<AnalysisSummary> recentAnalyses(ProjectActor actor, int limit) {
		int safeLimit = Math.min(Math.max(limit, 0), 50);
		if (safeLimit == 0) {
			return List.of();
		}
		List<VisibleAnalysis> recent = runs.findRecentVisible(actor.isAdmin(), actor.userId(),
				actor.canCreateProjects(), PageRequest.of(0, safeLimit));
		if (recent.isEmpty()) {
			return List.of();
		}
		List<AnalysisRun> recentRuns = recent.stream().map(VisibleAnalysis::getAnalysis).toList();
		Map<Long, Decision> decisions = decisionMap(recentRuns);
		List<ScanResultEntity> scans = scanResults.findByAnalysisRunIdInAndScanTypeIn(
				recentRuns.stream().map(AnalysisRun::getId).toList(), List.of(ScanType.DEPENDENCY, ScanType.QUALITY));
		Map<Long, QualitySummary> quality = qualitySummaries(scans.stream()
				.filter(scan -> scan.getScanType() == ScanType.QUALITY).toList());
		Map<Long, String> dependencies = scans.stream().filter(scan -> scan.getScanType() == ScanType.DEPENDENCY)
				.collect(Collectors.toMap(ScanResultEntity::getAnalysisRunId, DatabaseReportViewSource::dependencyLabel));
		return recent.stream().map(row -> {
			AnalysisRun run = row.getAnalysis();
			return new AnalysisSummary(run.getId(), run.getProjectId(), row.getProjectName(), run.getStatus(),
					decisions.get(run.getId()), run.getCommitSha(), run.getRequestedAt(), run.getFinishedAt(),
					quality.get(run.getId()), dependencies.get(run.getId()));
		}).toList();
	}

	private static String dependencyLabel(ScanResultEntity scan) {
		int total = scan.getTotalCount();
		String count = total + (total == 1 ? " finding" : " findings");
		return switch (scan.getOutcome()) {
			case SUCCESS -> count;
			case PARTIAL -> total > 0 ? count + " · partial coverage" : "Partial coverage";
			case UNSUPPORTED -> "Unsupported dependencies";
			case FAILED -> "OSV failed";
		};
	}

	private Map<Long, QualitySummary> qualitySummaries(List<ScanResultEntity> scans) {
		if (scans.isEmpty()) {
			return Map.of();
		}
		Map<Long, FindingCounts> counts = qualityFindings.countRetainedByScan(
				scans.stream().map(ScanResultEntity::getId).toList()).stream()
				.collect(Collectors.toMap(FindingCounts::getScanId, Function.identity()));
		Map<Long, QualitySummary> summaries = new HashMap<>();
		for (ScanResultEntity scan : scans) {
			FindingCounts count = counts.get(scan.getId());
			summaries.put(scan.getAnalysisRunId(), new QualitySummary(scan.getOutcome(), scan.getTotalCount(),
					count == null ? 0 : count.getRetained(), count == null ? 0 : count.getMajor()));
		}
		return summaries;
	}

	private Map<Long, Decision> decisionMap(List<AnalysisRun> list) {
		if (list.isEmpty()) {
			return Map.of();
		}
		List<Long> ids = list.stream().map(AnalysisRun::getId).toList();
		Map<Long, Decision> result = new HashMap<>();
		for (ReleaseReportEntity report : reports.findByAnalysisRunIdIn(ids)) {
			result.put(report.getAnalysisRunId(), report.getDecision());
		}
		return result;
	}

	private static <T> EvidenceSection<T> toSection(ScanResultEntity scan, String missingMessage,
			Function<ScanResultEntity, List<T>> loader) {
		if (scan == null) {
			return EvidenceSection.unavailable(missingMessage);
		}
		if (scan.getOutcome() == ScanOutcome.UNSUPPORTED || scan.getOutcome() == ScanOutcome.FAILED) {
			return EvidenceSection.unavailable(scan.getNote());
		}
		List<T> items = loader.apply(scan);
		if (scan.getOutcome() == ScanOutcome.PARTIAL || scan.getTotalCount() > items.size()) {
			String msg = scan.getNote() != null && !scan.getNote().isBlank()
					? scan.getNote()
					: scan.getCoverageSummary();
			return EvidenceSection.partial(msg, items, Math.max(scan.getTotalCount(), items.size()));
		}
		return EvidenceSection.complete(items);
	}
}
