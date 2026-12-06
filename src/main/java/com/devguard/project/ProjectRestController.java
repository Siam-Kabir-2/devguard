package com.devguard.project;

import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@Profile("!starter")
@RequestMapping("/api/v1/projects")
public class ProjectRestController {

	private final ProjectService service;

	private final ProjectActorResolver actors;

	public ProjectRestController(ProjectService service, ProjectActorResolver actors) {
		this.service = service;
		this.actors = actors;
	}

	@GetMapping
	public PagedResponse<ProjectResponse> list(@RequestParam(defaultValue = "") String q,
			@RequestParam(defaultValue = "false") boolean archived, @RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "10") int size, Authentication authentication) {
		ProjectActor actor = actors.resolve(authentication);
		return PagedResponse.of(service.list(actor, q, archived, page, size), ProjectResponse::from);
	}

	@PostMapping
	public ResponseEntity<ProjectResponse> create(@Valid @RequestBody CreateProjectRequest request,
			Authentication authentication) {
		Project project = service.create(actors.resolve(authentication), request.repositoryUrl(),
				request.displayName(), request.description());
		URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}")
			.buildAndExpand(project.getId()).toUri();
		return ResponseEntity.created(location).body(ProjectResponse.from(project));
	}

	@GetMapping("/{id}")
	public ProjectResponse get(@PathVariable long id, Authentication authentication) {
		return ProjectResponse.from(service.get(actors.resolve(authentication), id));
	}

	@PatchMapping("/{id}")
	public ProjectResponse update(@PathVariable long id, @Valid @RequestBody UpdateProjectRequest request,
			Authentication authentication) {
		return ProjectResponse.from(service.update(actors.resolve(authentication), id, request.displayName(),
				request.description()));
	}

	/** Archives the project. History is kept, so this is not a physical delete. */
	@DeleteMapping("/{id}")
	public ResponseEntity<Void> archive(@PathVariable long id, Authentication authentication) {
		service.archive(actors.resolve(authentication), id);
		return ResponseEntity.noContent().build();
	}

	@PutMapping("/{id}/reviewers/{userId}")
	public ResponseEntity<Void> grantReviewer(@PathVariable long id, @PathVariable long userId,
			Authentication authentication) {
		service.grantReviewer(actors.resolve(authentication), id, userId);
		return ResponseEntity.noContent().build();
	}

	@DeleteMapping("/{id}/reviewers/{userId}")
	public ResponseEntity<Void> revokeReviewer(@PathVariable long id, @PathVariable long userId,
			Authentication authentication) {
		service.revokeReviewer(actors.resolve(authentication), id, userId);
		return ResponseEntity.noContent().build();
	}
}
