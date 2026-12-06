package com.devguard.reportview;

import com.devguard.project.ProjectActor;
import com.devguard.project.ProjectActorResolver;
import com.devguard.project.ProjectException;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/** Report page for one scan. All data and access checks come from {@link ReportViewSource}. */
@Controller
public class ReportPageController {

	private final ReportViewSource source;

	private final ProjectActorResolver actors;

	public ReportPageController(ReportViewSource source, ProjectActorResolver actors) {
		this.source = source;
		this.actors = actors;
	}

	@GetMapping("/analyses/{id}/report")
	public String report(@PathVariable long id, Authentication authentication, Model model) {
		ProjectActor actor = actors.resolve(authentication);
		ReportView report = source.findReport(actor, id).orElseThrow(ReportNotFoundException::new);
		model.addAttribute("report", report);
		model.addAttribute("sampleData", source.sampleData());
		return "reports/detail";
	}

	@ExceptionHandler(ProjectException.class)
	public String handleProjectException(ProjectException ex, HttpServletResponse response, Model model) {
		response.setStatus(ex.getStatus().value());
		model.addAttribute("status", ex.getStatus().value());
		model.addAttribute("message", ex.getMessage());
		return "error/4xx";
	}
}
