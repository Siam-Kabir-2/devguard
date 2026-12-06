package com.devguard.project;

import static com.devguard.project.ProjectFixtures.project;
import static org.hamcrest.Matchers.endsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devguard.user.RoleRepository;
import com.devguard.user.UserAccountRepository;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** MockMvc tests with the real security chain; the service is mocked and no database is needed. */
@SpringBootTest(properties = "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration")
@AutoConfigureMockMvc
@WithMockUser(username = "7", roles = "SELLER")
class ProjectRestControllerTest {

	@Autowired
	private MockMvc mvc;

	@MockitoBean
	private ProjectService service;

	@MockitoBean
	private UserAccountRepository users;

	@MockitoBean
	private RoleRepository roles;

	@Test
	@WithMockUser(username = "7", roles = "SELLER")
	void listReturnsPagedProjects() throws Exception {
		given(service.list(any(ProjectActor.class), anyString(), anyBoolean(), anyInt(), anyInt()))
			.willReturn(new PageImpl<>(List.of(project(42, 7, "Shop")), PageRequest.of(0, 10), 1));

		mvc.perform(get("/api/v1/projects"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[0].id").value(42))
			.andExpect(jsonPath("$.items[0].repositoryUrl").value("https://github.com/acme/shop"))
			.andExpect(jsonPath("$.page").value(0))
			.andExpect(jsonPath("$.size").value(10))
			.andExpect(jsonPath("$.totalElements").value(1));
	}

	@Test
	void createReturns201WithLocation() throws Exception {
		given(service.create(any(ProjectActor.class), eq("https://github.com/acme/shop"), eq("Shop"), any()))
			.willReturn(project(42, 7, "Shop"));

		mvc.perform(post("/api/v1/projects").with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"repositoryUrl\":\"https://github.com/acme/shop\",\"displayName\":\"Shop\"}"))
			.andExpect(status().isCreated())
			.andExpect(header().string("Location", endsWith("/api/v1/projects/42")))
			.andExpect(jsonPath("$.id").value(42))
			.andExpect(jsonPath("$.ownerId").value(7))
			.andExpect(jsonPath("$.displayName").value("Shop"));
	}

	@Test
	void createWithoutCsrfTokenIsForbidden() throws Exception {
		mvc.perform(post("/api/v1/projects").contentType(MediaType.APPLICATION_JSON)
				.content("{\"repositoryUrl\":\"https://github.com/acme/shop\"}"))
			.andExpect(status().isForbidden());
	}

	@Test
	void createWithBlankUrlReturnsValidationProblem() throws Exception {
		mvc.perform(post("/api/v1/projects").with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"repositoryUrl\":\"  \"}"))
			.andExpect(status().isBadRequest())
			.andExpect(header().string("Content-Type", org.hamcrest.Matchers.containsString("application/problem+json")))
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
			.andExpect(jsonPath("$.fieldErrors.repositoryUrl").value("Enter a public GitHub repository URL."));
	}

	@Test
	void createWithMalformedJsonReturnsValidationProblem() throws Exception {
		mvc.perform(post("/api/v1/projects").with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{not json"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
	}

	@Test
	void createWithNonGitHubUrlReturnsFieldError() throws Exception {
		given(service.create(any(ProjectActor.class), anyString(), any(), any()))
			.willThrow(new InvalidRepositoryUrlException());

		mvc.perform(post("/api/v1/projects").with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"repositoryUrl\":\"https://example.com/a/b\"}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fieldErrors.repositoryUrl").exists());
	}

	@Test
	void duplicateRepositoryReturns409() throws Exception {
		given(service.create(any(ProjectActor.class), anyString(), any(), any()))
			.willThrow(new DuplicateProjectException());

		mvc.perform(post("/api/v1/projects").with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"repositoryUrl\":\"https://github.com/acme/shop\"}"))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("PROJECT_ALREADY_EXISTS"));
	}

	@Test
	void reviewerCreatingProjectReturns403() throws Exception {
		given(service.create(any(ProjectActor.class), anyString(), any(), any()))
			.willThrow(new ProjectAccessDeniedException());

		mvc.perform(post("/api/v1/projects").with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"repositoryUrl\":\"https://github.com/acme/shop\"}"))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("PROJECT_FORBIDDEN"));
	}

	@Test
	void getHiddenProjectReturns404() throws Exception {
		given(service.get(any(ProjectActor.class), eq(99L))).willThrow(new ProjectNotFoundException());

		mvc.perform(get("/api/v1/projects/99"))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("PROJECT_NOT_FOUND"));
	}

	@Test
	void patchUpdatesProject() throws Exception {
		given(service.update(any(ProjectActor.class), eq(42L), eq("Storefront"), any()))
			.willReturn(project(42, 7, "Storefront"));

		mvc.perform(patch("/api/v1/projects/42").with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"displayName\":\"Storefront\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.displayName").value("Storefront"));
	}

	@Test
	void patchWithBlankNameIsRejected() throws Exception {
		mvc.perform(patch("/api/v1/projects/42").with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"displayName\":\"   \"}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fieldErrors.displayName").exists());
	}

	@Test
	void deleteArchivesAndReturns204() throws Exception {
		mvc.perform(delete("/api/v1/projects/42").with(csrf()))
			.andExpect(status().isNoContent());

		verify(service).archive(any(ProjectActor.class), eq(42L));
	}

	@Test
	void archivedProjectUpdateReturns409() throws Exception {
		given(service.update(any(ProjectActor.class), anyLong(), any(), any()))
			.willThrow(new ProjectArchivedException());

		mvc.perform(patch("/api/v1/projects/42").with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"description\":\"x\"}"))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("PROJECT_ARCHIVED"));
	}

	@Test
	void grantAndRevokeReviewerReturn204() throws Exception {
		mvc.perform(put("/api/v1/projects/42/reviewers/9").with(csrf()))
			.andExpect(status().isNoContent());
		mvc.perform(delete("/api/v1/projects/42/reviewers/9").with(csrf()))
			.andExpect(status().isNoContent());

		verify(service).grantReviewer(any(ProjectActor.class), eq(42L), eq(9L));
		verify(service).revokeReviewer(any(ProjectActor.class), eq(42L), eq(9L));
	}

	@Test
	void unknownReviewerReturns404() throws Exception {
		willThrow(new ReviewerNotFoundException()).given(service)
			.grantReviewer(any(ProjectActor.class), anyLong(), anyLong());

		mvc.perform(put("/api/v1/projects/42/reviewers/999").with(csrf()))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("REVIEWER_NOT_FOUND"));
	}

	@Test
	@WithAnonymousUser
	void anonymousRequestReturns401() throws Exception {
		mvc.perform(get("/api/v1/projects"))
			.andExpect(status().isUnauthorized());
	}

	@Test
	@WithMockUser(username = "not-a-number", roles = "SELLER")
	void sessionWithoutNumericUserIdIsForbidden() throws Exception {
		mvc.perform(get("/api/v1/projects"))
			.andExpect(status().isForbidden());
	}
}
