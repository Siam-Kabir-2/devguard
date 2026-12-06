package com.devguard.report;

import com.devguard.analysis.AnalysisRun;
import com.devguard.analysis.AnalysisRunRepository;
import com.devguard.analysis.PipelineRunEntity;
import com.devguard.analysis.PipelineRunRepository;
import com.devguard.analysis.QualityFindingEntity;
import com.devguard.analysis.QualityFindingRepository;
import com.devguard.analysis.ScanResultEntity;
import com.devguard.analysis.ScanResultRepository;
import com.devguard.analysis.ScanType;
import com.devguard.analysis.VulnerabilityFindingEntity;
import com.devguard.analysis.VulnerabilityFindingRepository;
import com.devguard.config.ConditionalOnPersistence;
import com.devguard.project.PagedResponse;
import com.devguard.project.ProjectAccess;
import com.devguard.project.ProjectActor;
import com.devguard.project.ProjectNotFoundException;
import com.devguard.project.ProjectService;
import com.devguard.qualityscan.QualityFinding;
import com.devguard.report.ReportResponse.ScanCoverageSummary;
import com.devguard.reportview.GateResult;
import com.devguard.reportview.ReportNotFoundException;
import com.devguard.reportview.VulnerabilityView;
import com.devguard.reportview.WorkflowRunView;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only service for immutable release reports and paginated scan findings. */
@Service
@Profile("!starter")
@ConditionalOnPersistence
public class ReportService {

	public static final int MAX_PAGE_SIZE = 50;

	private final ReleaseReportRepository reports;
	private final ReleaseGateResultRepository gateResults;
	private final AnalysisRunRepository runs;
	private final ScanResultRepository scanResults;
	private final VulnerabilityFindingRepository vulnerabilities;
	private final QualityFindingRepository qualityFindings;
	private final PipelineRunRepository pipelineRuns;
	private final ProjectService projectService;

	public ReportService(ReleaseReportRepository reports, ReleaseGateResultRepository gateResults,
			AnalysisRunRepository runs, ScanResultRepository scanResults,
			VulnerabilityFindingRepository vulnerabilities, QualityFindingRepository qualityFindings,
			PipelineRunRepository pipelineRuns, ProjectService projectService) {
		this.reports = reports;
		this.gateResults = gateResults;
		this.runs = runs;
		this.scanResults = scanResults;
		this.vulnerabilities = vulnerabilities;
		this.qualityFindings = qualityFindings;
		this.pipelineRuns = pipelineRuns;
		this.projectService = projectService;
	}

	@Transactional(readOnly = true)
	public ReportResponse getReport(ProjectActor actor, long reportId) {
		ReleaseReportEntity report = reports.findById(reportId)
				.orElseThrow(ReportNotFoundException::new);
		AnalysisRun run = findRun(report.getAnalysisRunId());
		ProjectAccess access = resolveReportAccess(actor, run);
		return toResponse(report, run, access);
	}

	@Transactional(readOnly = true)
	public ReportResponse getReportForAnalysis(ProjectActor actor, long analysisId) {
		AnalysisRun run = findRun(analysisId);
		ProjectAccess access = resolveReportAccess(actor, run);
		ReleaseReportEntity report = reports.findByAnalysisRunId(run.getId())
				.orElseThrow(ReportNotFoundException::new);
		return toResponse(report, run, access);
	}

	@Transactional(readOnly = true)
	public PagedResponse<VulnerabilityView> listVulnerabilities(ProjectActor actor, long analysisId,
			int page, int size) {
		ScanResultEntity scan = findAuthorizedScan(actor, analysisId, ScanType.DEPENDENCY);
		if (scan == null) {
			return new PagedResponse<>(List.of(), Math.max(page, 0), clampSize(size), 0);
		}
		Pageable pageable = PageRequest.of(Math.max(page, 0), clampSize(size));
		return PagedResponse.of(vulnerabilities.findByScanResultIdOrderByIdAsc(scan.getId(), pageable),
				ReportService::toVulnerabilityView);
	}

	@Transactional(readOnly = true)
	public PagedResponse<QualityFinding> listQualityFindings(ProjectActor actor, long analysisId,
			int page, int size) {
		ScanResultEntity scan = findAuthorizedScan(actor, analysisId, ScanType.QUALITY);
		if (scan == null) {
			return new PagedResponse<>(List.of(), Math.max(page, 0), clampSize(size), 0);
		}
		Pageable pageable = PageRequest.of(Math.max(page, 0), clampSize(size));
		return PagedResponse.of(qualityFindings.findByScanResultIdOrderByPriorityAscIdAsc(scan.getId(), pageable),
				ReportService::toQualityFinding);
	}

	@Transactional(readOnly = true)
	public PagedResponse<WorkflowRunView> listWorkflowRuns(ProjectActor actor, long analysisId,
			int page, int size) {
		ScanResultEntity scan = findAuthorizedScan(actor, analysisId, ScanType.PIPELINE);
		if (scan == null) {
			return new PagedResponse<>(List.of(), Math.max(page, 0), clampSize(size), 0);
		}
		Pageable pageable = PageRequest.of(Math.max(page, 0), clampSize(size));
		return PagedResponse.of(pipelineRuns.findByScanResultIdOrderByIdAsc(scan.getId(), pageable),
				ReportService::toWorkflowRunView);
	}

	public static VulnerabilityView toVulnerabilityView(VulnerabilityFindingEntity entity) {
		String severityText = entity.getCvssScore() != null
				? String.format("%s (%.1f)", entity.getSeverity(), entity.getCvssScore())
				: entity.getSeverity();
		String summary = entity.getSummary();
		if (entity.getFixedVersions() != null && !entity.getFixedVersions().isBlank()) {
			summary = (summary == null || summary.isBlank() ? "" : summary + " ")
					+ "Fixed in: " + entity.getFixedVersions();
		}
		return new VulnerabilityView(entity.getAdvisoryId(), entity.getPackageName(),
				entity.getPackageVersion(), severityText, summary, entity.getReferenceUrl());
	}

	public static QualityFinding toQualityFinding(QualityFindingEntity entity) {
		return new QualityFinding(entity.getFilePath(), entity.getRuleId(), entity.getLineNumber(),
				entity.getPriority(), entity.getMessage());
	}

	public static WorkflowRunView toWorkflowRunView(PipelineRunEntity entity) {
		return new WorkflowRunView(entity.getWorkflowName(), entity.getProviderRunId(), entity.getStatus(),
				entity.getConclusion(), entity.getHeadSha(), entity.getRunUrl(), entity.getCompletedAt());
	}

	private ReportResponse toResponse(ReleaseReportEntity report, AnalysisRun run, ProjectAccess access) {
		List<GateResult> gates = gateResults.findByReleaseReportIdOrderByGateOrderAsc(report.getId()).stream()
				.map(g -> new GateResult(g.getGateId(), g.getLabel(), g.getStatus(), g.getReason()))
				.toList();
		List<ScanCoverageSummary> coverage = scanResults.findByAnalysisRunIdOrderByIdAsc(run.getId()).stream()
				.map(s -> new ScanCoverageSummary(
						s.getScanType().name(),
						s.getOutcome().name(),
						s.getToolName(),
						s.getToolVersion(),
						s.getTotalCount(),
						s.getCoverageSummary(),
						s.getFailureCode()))
				.toList();
		return new ReportResponse(
				report.getId(),
				run.getId(),
				run.getProjectId(),
				access.repositoryUrl(),
				run.getStatus(),
				report.getDecision(),
				run.getCommitSha(),
				run.getPolicyLabel(),
				gates,
				coverage,
				run.getRequestedAt(),
				run.getFinishedAt(),
				report.getCreatedAt());
	}

	private ScanResultEntity findAuthorizedScan(ProjectActor actor, long analysisId, ScanType scanType) {
		AnalysisRun run = findRun(analysisId);
		resolveReportAccess(actor, run);
		return scanResults.findByAnalysisRunIdOrderByIdAsc(run.getId()).stream()
				.filter(s -> s.getScanType() == scanType)
				.findFirst()
				.orElse(null);
	}

	private AnalysisRun findRun(long analysisId) {
		return runs.findById(analysisId).orElseThrow(ReportNotFoundException::new);
	}

	private ProjectAccess resolveReportAccess(ProjectActor actor, AnalysisRun run) {
		try {
			return projectService.resolveAccess(actor, run.getProjectId());
		}
		catch (ProjectNotFoundException ex) {
			throw new ReportNotFoundException();
		}
	}

	private static int clampSize(int size) {
		return Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
	}
}
