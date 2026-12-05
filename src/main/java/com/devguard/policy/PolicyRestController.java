package com.devguard.policy;

import com.devguard.config.ConditionalOnPersistence;
import com.devguard.project.PagedResponse;
import com.devguard.project.ProjectActorResolver;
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
@ConditionalOnPersistence
@RequestMapping("/api/v1")
public class PolicyRestController {

	private final PolicyService service;
	private final ProjectActorResolver actors;

	public PolicyRestController(PolicyService service, ProjectActorResolver actors) {
		this.service = service;
		this.actors = actors;
	}

	@GetMapping("/policies")
	public PagedResponse<PolicyResponse> list(@RequestParam(defaultValue = "true") boolean activeOnly,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
			Authentication authentication) {
		return PagedResponse.of(service.list(actors.resolve(authentication), activeOnly, page, size),
				PolicyResponse::from);
	}

	@PostMapping("/policies")
	public ResponseEntity<PolicyResponse> create(@Valid @RequestBody CreatePolicyRequest request,
			Authentication authentication) {
		ReleasePolicy policy = service.create(actors.resolve(authentication), request);
		URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}")
				.buildAndExpand(policy.getId()).toUri();
		return ResponseEntity.created(location).body(PolicyResponse.from(policy));
	}

	@GetMapping("/policies/{id}")
	public PolicyResponse get(@PathVariable long id) {
		return PolicyResponse.from(service.get(id));
	}

	@PatchMapping("/policies/{id}")
	public PolicyResponse update(@PathVariable long id, @Valid @RequestBody UpdatePolicyRequest request,
			Authentication authentication) {
		return PolicyResponse.from(service.update(actors.resolve(authentication), id, request));
	}

	@DeleteMapping("/policies/{id}")
	public ResponseEntity<Void> deactivate(@PathVariable long id, Authentication authentication) {
		service.deactivate(actors.resolve(authentication), id);
		return ResponseEntity.noContent().build();
	}

	@GetMapping("/projects/{projectId}/policy")
	public ProjectPolicyAssignmentResponse projectPolicy(@PathVariable long projectId,
			Authentication authentication) {
		return service.getProjectPolicy(actors.resolve(authentication), projectId);
	}

	@PutMapping("/projects/{projectId}/policy")
	public ProjectPolicyAssignmentResponse assignProjectPolicy(@PathVariable long projectId,
			@Valid @RequestBody AssignProjectPolicyRequest request, Authentication authentication) {
		return service.assignToProject(actors.resolve(authentication), projectId, request.policyId());
	}
}
