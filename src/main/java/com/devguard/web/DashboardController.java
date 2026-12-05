package com.devguard.web;

import com.devguard.project.Project;
import com.devguard.project.ProjectActor;
import com.devguard.project.ProjectActorResolver;
import com.devguard.project.ProjectException;
import com.devguard.project.ProjectResponse;
import com.devguard.project.ProjectService;
import com.devguard.reportview.AnalysisSummary;
import com.devguard.reportview.Decision;
import com.devguard.reportview.ReportViewSource;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Dashboard with real figures. Project counts come from {@link ProjectService} (absent in the starter
 * profile, which has no database) and scans from {@link ReportViewSource}. Nothing is invented: when
 * a source has no data the page shows an empty state.
 */
@Controller
public class DashboardController {

	private static final int RECENT_PROJECTS = 5;

	private static final int RECENT_SCANS = 10;

	private final ObjectProvider<ProjectService> projects;

	private final ReportViewSource reports;

	private final ProjectActorResolver actors;

	public DashboardController(ObjectProvider<ProjectService> projects, ReportViewSource reports,
			ProjectActorResolver actors) {
		this.projects = projects;
		this.reports = reports;
		this.actors = actors;
	}

	@GetMapping("/dashboard")
	public String dashboard(Authentication authentication, Model model) {
		ProjectActor actor = actors.resolve(authentication);
		ProjectService service = projects.getIfAvailable();
		model.addAttribute("projectsAvailable", service != null);
		model.addAttribute("canCreate", actor.canCreateProjects());
		if (service != null) {
			Page<Project> page = service.list(actor, "", false, 0, RECENT_PROJECTS);
			model.addAttribute("projectCount", page.getTotalElements());
			model.addAttribute("recentProjects", page.getContent().stream().map(ProjectResponse::from).toList());
		}

		List<AnalysisSummary> scans = reports.recentAnalyses(actor, RECENT_SCANS);
		model.addAttribute("scans", scans);
		model.addAttribute("readyCount", scans.stream().filter(scan -> scan.decision() == Decision.READY).count());
		model.addAttribute("notReadyCount",
				scans.stream().filter(scan -> scan.decision() == Decision.NOT_READY).count());
		model.addAttribute("incompleteCount",
				scans.stream().filter(scan -> scan.decision() == Decision.INCOMPLETE).count());
		model.addAttribute("inProgressCount", scans.stream().filter(scan -> scan.status().isActive()).count());
		model.addAttribute("failedCount", scans.stream().filter(scan -> scan.status().isFailed()).count());
		model.addAttribute("sampleData", reports.sampleData());
		return "dashboard/index";
	}

	@ExceptionHandler(ProjectException.class)
	public String handleProjectException(ProjectException ex, HttpServletResponse response, Model model) {
		response.setStatus(ex.getStatus().value());
		model.addAttribute("status", ex.getStatus().value());
		model.addAttribute("message", ex.getMessage());
		return "error/4xx";
	}
}
