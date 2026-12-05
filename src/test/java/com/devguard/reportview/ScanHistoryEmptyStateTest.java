package com.devguard.reportview;

import static com.devguard.project.ProjectFixtures.project;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import com.devguard.project.ProjectRepository;
import com.devguard.project.ProjectReviewerRepository;
import com.devguard.user.RoleRepository;
import com.devguard.user.UserAccountRepository;
import com.devguard.project.ProjectAccess;
import com.devguard.project.ProjectActor;
import com.devguard.project.ProjectNotFoundException;
import com.devguard.project.ProjectService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Default source (no scans exist yet) combined with the real project rules: honest empty state. */
@SpringBootTest(properties = "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration")
@MockitoBean(types = {
		UserAccountRepository.class,
		RoleRepository.class,
		ProjectRepository.class,
		ProjectReviewerRepository.class
})
@AutoConfigureMockMvc
@WithMockUser(username = "7", roles = "SELLER")
class ScanHistoryEmptyStateTest {

	@Autowired
	private MockMvc mvc;

	@MockitoBean
	private ProjectService projects;

	@Test
	void visibleProjectWithoutScansShowsEmptyStateAndRunButton() throws Exception {
		given(projects.get(any(ProjectActor.class), eq(5L))).willReturn(project(5, 7, "Shop"));
		given(projects.resolveAccess(any(ProjectActor.class), eq(5L)))
			.willReturn(new ProjectAccess(5, 7, "https://github.com/acme/shop", false, true));

		mvc.perform(get("/projects/5/analyses"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("No scans yet")))
			.andExpect(content().string(containsString("data-start-scan")))
			.andExpect(content().string(containsString("Shop")));
	}

	@Test
	void hiddenProjectIsNotFound() throws Exception {
		given(projects.get(any(ProjectActor.class), eq(9L))).willThrow(new ProjectNotFoundException());

		mvc.perform(get("/projects/9/analyses"))
			.andExpect(status().isNotFound());
	}

	@Test
	void reportsDoNotExistYet() throws Exception {
		mvc.perform(get("/analyses/1/report"))
			.andExpect(status().isNotFound());
	}
}
