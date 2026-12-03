package com.devguard.project;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Server-rendered project pages. They call the same {@link ProjectService} as the REST API. */
@Controller
@Profile("!starter")
@RequestMapping("/projects")
public class ProjectPageController {

	static final int PAGE_SIZE = 10;

	private final ProjectService service;

	private final ProjectActorResolver actors;

	public ProjectPageController(ProjectService service, ProjectActorResolver actors) {
		this.service = service;
		this.actors = actors;
	}

	@GetMapping
	public String list(@RequestParam(defaultValue = "") String q,
			@RequestParam(defaultValue = "false") boolean archived, @RequestParam(defaultValue = "0") int page,
			Authentication authentication, Model model) {
		ProjectActor actor = actors.resolve(authentication);
		Page<Project> result = service.list(actor, q, archived, page, PAGE_SIZE);
		model.addAttribute("projects", result.getContent().stream().map(ProjectResponse::from).toList());
		model.addAttribute("page", result.getNumber());
		model.addAttribute("totalPages", result.getTotalPages());
		model.addAttribute("totalElements", result.getTotalElements());
		model.addAttribute("q", q);
		model.addAttribute("archived", archived);
		model.addAttribute("actorId", actor.userId());
		model.addAttribute("admin", actor.isAdmin());
		model.addAttribute("canCreate", actor.canCreateProjects());
		return "projects/list";
	}

	@GetMapping("/new")
	public String newForm(Authentication authentication, Model model) {
		requireCanCreate(authentication);
		model.addAttribute("form", new ProjectForm());
		return "projects/form";
	}

	@PostMapping
	public String create(@Valid @ModelAttribute("form") ProjectForm form, BindingResult result,
			Authentication authentication, RedirectAttributes redirect) {
		ProjectActor actor = requireCanCreate(authentication);
		if (result.hasErrors()) {
			return "projects/form";
		}
		try {
			Project project = service.create(actor, form.getRepositoryUrl(), form.getDisplayName(),
					form.getDescription());
			redirect.addFlashAttribute("flashSuccess", "Project added.");
			return "redirect:/projects/" + project.getId();
		}
		catch (InvalidRepositoryUrlException | DuplicateProjectException ex) {
			result.rejectValue("repositoryUrl", ex.getCode(), ex.getMessage());
			return "projects/form";
		}
	}

	@GetMapping("/{id}")
	public String detail(@PathVariable long id, Authentication authentication, Model model) {
		ProjectActor actor = actors.resolve(authentication);
		ProjectAccess access = service.resolveAccess(actor, id);
		model.addAttribute("project", ProjectResponse.from(service.get(actor, id)));
		model.addAttribute("canManage", access.canManage());
		return "projects/detail";
	}

	@GetMapping("/{id}/edit")
	public String editForm(@PathVariable long id, Authentication authentication, Model model) {
		ProjectActor actor = actors.resolve(authentication);
		Project project = service.get(actor, id);
		requireManage(actor, id);
		model.addAttribute("project", ProjectResponse.from(project));
		model.addAttribute("form", ProjectEditForm.from(project));
		return "projects/edit";
	}

	@PostMapping("/{id}/edit")
	public String update(@PathVariable long id, @Valid @ModelAttribute("form") ProjectEditForm form,
			BindingResult result, Authentication authentication, Model model, RedirectAttributes redirect) {
		ProjectActor actor = actors.resolve(authentication);
		if (result.hasErrors()) {
			requireManage(actor, id);
			model.addAttribute("project", ProjectResponse.from(service.get(actor, id)));
			return "projects/edit";
		}
		service.update(actor, id, form.getDisplayName(), form.getDescription() == null ? "" : form.getDescription());
		redirect.addFlashAttribute("flashSuccess", "Project updated.");
		return "redirect:/projects/" + id;
	}

	@PostMapping("/{id}/archive")
	public String archive(@PathVariable long id, Authentication authentication, RedirectAttributes redirect) {
		service.archive(actors.resolve(authentication), id);
		redirect.addFlashAttribute("flashSuccess", "Project archived. Its history is kept.");
		return "redirect:/projects";
	}

	@ExceptionHandler(ProjectException.class)
	public String handleProjectException(ProjectException ex, HttpServletResponse response, Model model) {
		response.setStatus(ex.getStatus().value());
		model.addAttribute("status", ex.getStatus().value());
		model.addAttribute("message", ex.getMessage());
		return "error/4xx";
	}

	private ProjectActor requireCanCreate(Authentication authentication) {
		ProjectActor actor = actors.resolve(authentication);
		if (!actor.canCreateProjects()) {
			throw new ProjectAccessDeniedException();
		}
		return actor;
	}

	private void requireManage(ProjectActor actor, long id) {
		if (!service.resolveAccess(actor, id).canManage()) {
			throw new ProjectAccessDeniedException();
		}
	}
}
