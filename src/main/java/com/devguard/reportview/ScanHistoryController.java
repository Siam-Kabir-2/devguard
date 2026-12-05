package com.devguard.reportview;

import com.devguard.project.ProjectActor;
import com.devguard.project.ProjectActorResolver;
import com.devguard.project.ProjectException;
import com.devguard.project.ProjectNotFoundException;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

/** Scan history of one project. A project the user cannot see is reported as not found. */
@Controller
public class ScanHistoryController {

	static final int PAGE_SIZE = 10;

	private final ReportViewSource source;

	private final ProjectActorResolver actors;

	public ScanHistoryController(ReportViewSource source, ProjectActorResolver actors) {
		this.source = source;
		this.actors = actors;
	}

	@GetMapping("/projects/{id}/analyses")
	public String history(@PathVariable long id, @RequestParam(defaultValue = "0") int page,
			Authentication authentication, Model model) {
		ProjectActor actor = actors.resolve(authentication);
		ProjectScans history = source.findProjectScans(actor, id, Math.max(page, 0), PAGE_SIZE)
			.orElseThrow(ProjectNotFoundException::new);
		model.addAttribute("history", history);
		model.addAttribute("sampleData", source.sampleData());
		return "reports/history";
	}

	@ExceptionHandler(ProjectException.class)
	public String handleProjectException(ProjectException ex, HttpServletResponse response, Model model) {
		response.setStatus(ex.getStatus().value());
		model.addAttribute("status", ex.getStatus().value());
		model.addAttribute("message", ex.getMessage());
		return "error/4xx";
	}
}
