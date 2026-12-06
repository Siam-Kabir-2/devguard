package com.devguard.analysis;

import com.devguard.config.ConditionalOnPersistence;
import com.devguard.project.PagedResponse;
import com.devguard.project.ProjectActorResolver;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@Profile("!starter")
@ConditionalOnPersistence
@RequestMapping("/api/v1")
public class AnalysisRestController {

	private final AnalysisFacade facade;
	private final ProjectActorResolver actors;

	public AnalysisRestController(AnalysisFacade facade, ProjectActorResolver actors) {
		this.facade = facade;
		this.actors = actors;
	}

	@PostMapping("/projects/{projectId}/analyses")
	public ResponseEntity<AnalysisRunResponse> start(@PathVariable long projectId,
			@Valid @RequestBody(required = false) StartAnalysisRequest request,
			Authentication authentication) {
		String branch = request == null ? null : request.branch();
		AnalysisRun queued = facade.requestAnalysis(actors.resolve(authentication), projectId, branch);
		URI location = ServletUriComponentsBuilder.fromCurrentContextPath()
				.path("/api/v1/analyses/{id}")
				.buildAndExpand(queued.getId())
				.toUri();
		return ResponseEntity.accepted().location(location).body(AnalysisRunResponse.from(queued));
	}

	@GetMapping("/projects/{projectId}/analyses")
	public PagedResponse<AnalysisRunResponse> listForProject(@PathVariable long projectId,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "10") int size,
			Authentication authentication) {
		return PagedResponse.of(
				facade.listProjectAnalyses(actors.resolve(authentication), projectId, page, size),
				AnalysisRunResponse::from);
	}

	@GetMapping("/analyses/{analysisId}")
	public AnalysisRunResponse get(@PathVariable long analysisId, Authentication authentication) {
		return AnalysisRunResponse.from(facade.getAnalysis(actors.resolve(authentication), analysisId));
	}
}
