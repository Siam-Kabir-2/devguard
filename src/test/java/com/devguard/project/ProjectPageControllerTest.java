package com.devguard.project;

import static com.devguard.project.ProjectFixtures.project;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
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
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Renders the real Thymeleaf templates through the real security chain; the service is mocked. */
@SpringBootTest(properties = "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration")
@MockitoBean(types = {
		UserAccountRepository.class,
		RoleRepository.class,
		ProjectRepository.class,
		ProjectReviewerRepository.class
})
@AutoConfigureMockMvc
@WithMockUser(username = "7", roles = "SELLER")
class ProjectPageControllerTest {

	@Autowired
	private MockMvc mvc;

	@MockitoBean
	private ProjectService service;

	@Test
	void listShowsProjectsWithEditLinkForOwner() throws Exception {
		given(service.list(any(ProjectActor.class), anyString(), anyBoolean(), anyInt(), anyInt()))
			.willReturn(new PageImpl<>(List.of(project(42, 7, "Shop")), PageRequest.of(0, 10), 1));

		mvc.perform(get("/projects"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("<h1>Projects</h1>")))
			.andExpect(content().string(containsString("href=\"/projects/42\"")))
			.andExpect(content().string(containsString("href=\"/projects/42/edit\"")))
			.andExpect(content().string(containsString("https://github.com/acme/shop")));
	}

	@Test
	void listHidesEditLinkForProjectsOwnedBySomeoneElse() throws Exception {
		given(service.list(any(ProjectActor.class), anyString(), anyBoolean(), anyInt(), anyInt()))
			.willReturn(new PageImpl<>(List.of(project(43, 99, "Shared")), PageRequest.of(0, 10), 1));

		mvc.perform(get("/projects"))
			.andExpect(status().isOk())
			.andExpect(content().string(not(containsString("/projects/43/edit"))));
	}

	@Test
	void emptyListShowsEmptyStateWithAddAction() throws Exception {
		given(service.list(any(ProjectActor.class), anyString(), anyBoolean(), anyInt(), anyInt()))
			.willReturn(new PageImpl<>(List.of(), PageRequest.of(0, 10), 0));

		mvc.perform(get("/projects"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("No projects yet")))
			.andExpect(content().string(containsString("href=\"/projects/new\"")));
	}

	@Test
	@WithMockUser(username = "9", roles = "BUYER")
	void reviewerSeesNoAddActionAndCannotOpenTheForm() throws Exception {
		given(service.list(any(ProjectActor.class), anyString(), anyBoolean(), anyInt(), anyInt()))
			.willReturn(new PageImpl<>(List.of(), PageRequest.of(0, 10), 0));

		mvc.perform(get("/projects"))
			.andExpect(status().isOk())
			.andExpect(content().string(not(containsString("href=\"/projects/new\""))));
		mvc.perform(get("/projects/new"))
			.andExpect(status().isForbidden());
	}

	@Test
	void addFormRendersLabelledFieldsAndCsrfToken() throws Exception {
		mvc.perform(get("/projects/new"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("for=\"repositoryUrl\"")))
			.andExpect(content().string(containsString("name=\"repositoryUrl\"")))
			.andExpect(content().string(containsString("name=\"_csrf\"")));
	}

	@Test
	void createRedirectsToDetailAfterSuccess() throws Exception {
		given(service.create(any(ProjectActor.class), eq("https://github.com/acme/shop"), any(), any()))
			.willReturn(project(42, 7, "Shop"));

		mvc.perform(post("/projects").with(csrf()).param("repositoryUrl", "https://github.com/acme/shop"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/projects/42"));
	}

	@Test
	void createWithBlankUrlRedisplaysFormWithError() throws Exception {
		mvc.perform(post("/projects").with(csrf()).param("repositoryUrl", " ").param("displayName", "Kept name"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("Enter a public GitHub repository URL.")))
			.andExpect(content().string(containsString("Kept name")));
	}

	@Test
	void createWithDuplicateRepositoryShowsFieldError() throws Exception {
		given(service.create(any(ProjectActor.class), anyString(), any(), any()))
			.willThrow(new DuplicateProjectException());

		mvc.perform(post("/projects").with(csrf()).param("repositoryUrl", "https://github.com/acme/shop"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("You already added this repository.")));
	}

	@Test
	void createWithoutCsrfTokenIsForbidden() throws Exception {
		mvc.perform(post("/projects").param("repositoryUrl", "https://github.com/acme/shop"))
			.andExpect(status().isForbidden());
	}

	@Test
	void detailEscapesUntrustedProjectText() throws Exception {
		given(service.get(any(ProjectActor.class), eq(42L)))
			.willReturn(project(42, 7, "<script>alert(1)</script>"));
		given(service.resolveAccess(any(ProjectActor.class), eq(42L)))
			.willReturn(new ProjectAccess(42, 7, "https://github.com/acme/shop", false, true));

		mvc.perform(get("/projects/42"))
			.andExpect(status().isOk())
			.andExpect(content().string(not(containsString("<script>alert(1)</script>"))))
			.andExpect(content().string(containsString("&lt;script&gt;alert(1)&lt;/script&gt;")))
			.andExpect(content().string(containsString("href=\"/projects/42/analyses\"")))
			.andExpect(content().string(containsString("action=\"/projects/42/archive\"")));
	}

	@Test
	void detailOfHiddenProjectShowsNotFoundPage() throws Exception {
		given(service.resolveAccess(any(ProjectActor.class), eq(99L))).willThrow(new ProjectNotFoundException());

		mvc.perform(get("/projects/99"))
			.andExpect(status().isNotFound())
			.andExpect(content().string(containsString("We couldn't find that page")));
	}

	@Test
	void archiveRedirectsToListWithFlashMessage() throws Exception {
		mvc.perform(post("/projects/42/archive").with(csrf()))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/projects"));

		verify(service).archive(any(ProjectActor.class), eq(42L));
	}

	@Test
	void editFormIsForbiddenForReaders() throws Exception {
		given(service.get(any(ProjectActor.class), eq(42L))).willReturn(project(42, 99, "Shop"));
		given(service.resolveAccess(any(ProjectActor.class), eq(42L)))
			.willReturn(new ProjectAccess(42, 99, "https://github.com/acme/shop", false, false));

		mvc.perform(get("/projects/42/edit"))
			.andExpect(status().isForbidden());
	}

	@Test
	@WithAnonymousUser
	void anonymousUsersAreSentToSignIn() throws Exception {
		mvc.perform(get("/projects"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/login"));
	}
}
