package com.devguard.report;

import com.devguard.config.ConditionalOnPersistence;
import com.devguard.project.PagedResponse;
import com.devguard.project.ProjectActorResolver;
import com.devguard.qualityscan.QualityFinding;
import com.devguard.reportview.VulnerabilityView;
import com.devguard.reportview.WorkflowRunView;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("!starter")
@ConditionalOnPersistence
@RequestMapping("/api/v1")
public class ReportRestController {

	private final ReportService service;
	private final ProjectActorResolver actors;

	public ReportRestController(ReportService service, ProjectActorResolver actors) {
		this.service = service;
		this.actors = actors;
	}

	@GetMapping("/reports/{reportId}")
	public ReportResponse getReport(@PathVariable long reportId, Authentication authentication) {
		return service.getReport(actors.resolve(authentication), reportId);
	}

	@GetMapping("/analyses/{analysisId}/report")
	public ReportResponse getReportForAnalysis(@PathVariable long analysisId, Authentication authentication) {
		return service.getReportForAnalysis(actors.resolve(authentication), analysisId);
	}

	@GetMapping("/analyses/{analysisId}/vulnerabilities")
	public PagedResponse<VulnerabilityView> vulnerabilities(@PathVariable long analysisId,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
			Authentication authentication) {
		return service.listVulnerabilities(actors.resolve(authentication), analysisId, page, size);
	}

	@GetMapping("/analyses/{analysisId}/quality")
	public PagedResponse<QualityFinding> quality(@PathVariable long analysisId,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
			Authentication authentication) {
		return service.listQualityFindings(actors.resolve(authentication), analysisId, page, size);
	}

	@GetMapping("/analyses/{analysisId}/workflows")
	public PagedResponse<WorkflowRunView> workflows(@PathVariable long analysisId,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
			Authentication authentication) {
		return service.listWorkflowRuns(actors.resolve(authentication), analysisId, page, size);
	}
}
