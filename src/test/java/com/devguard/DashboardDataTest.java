package com.devguard;

import static com.devguard.project.ProjectFixtures.project;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import com.devguard.project.ProjectRepository;
import com.devguard.project.ProjectReviewerRepository;
import com.devguard.user.RoleRepository;
import com.devguard.user.UserAccountRepository;
import com.devguard.project.Project;
import com.devguard.project.ProjectActor;
import com.devguard.project.ProjectService;
import com.devguard.reportview.AnalysisSummary;
import com.devguard.reportview.Decision;
import com.devguard.reportview.ReportViewSource;
import com.devguard.reportview.ScanStatus;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Dashboard with the project and scan sources present, as in a real (non-starter) run. */
@SpringBootTest(properties = "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration")
@MockitoBean(types = {
		UserAccountRepository.class,
		RoleRepository.class,
		ProjectRepository.class,
		ProjectReviewerRepository.class
})
@AutoConfigureMockMvc

@WithMockUser(username = "7", roles = "SELLER")
class DashboardDataTest {

	private static final Instant NOW = Instant.parse("2026-12-04T10:00:00Z");

	private static final String SHA = "a1".repeat(20);

	@Autowired
	private MockMvc mvc;

	@MockitoBean
	private ProjectService projects;

	@MockitoBean
	private ReportViewSource reports;

	private void givenProjects(List<Project> items, long total) {
		int pageSize = Math.max(items.size(), 1);

		given(projects.list(any(ProjectActor.class), anyString(), anyBoolean(), anyInt(), anyInt()))
				.willReturn(new PageImpl<>(items, PageRequest.of(0, pageSize), total));
	}

	@Test
	void showsRealProjectCountRecentProjectsAndRecentScans() throws Exception {
		givenProjects(List.of(project(42, 7, "Shop"), project(43, 7, "Blog")), 3);
		given(reports.recentAnalyses(any(ProjectActor.class), anyInt())).willReturn(List.of(
				new AnalysisSummary(3, 42, "Shop", ScanStatus.RUNNING, null, SHA, NOW, null),
				new AnalysisSummary(2, 42, "Shop", ScanStatus.COMPLETED, Decision.NOT_READY, SHA, NOW, NOW),
				new AnalysisSummary(1, 43, "Blog", ScanStatus.COMPLETED, Decision.READY, SHA, NOW, NOW)));

		mvc.perform(get("/dashboard"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("<p class=\"metric\">3</p>")))
			.andExpect(content().string(containsString("href=\"/projects/42\"")))
			.andExpect(content().string(containsString("href=\"/analyses/2/report\"")))
			.andExpect(content().string(containsString("Based on your 3 most recent scans.")))
			.andExpect(content().string(containsString("No decision yet")))
			.andExpect(content().string(not(containsString("No scans to show"))))
			.andExpect(content().string(not(containsString("Sample data"))));
	}

	@Test
	void emptySourcesShowEmptyStatesNotZeros() throws Exception {
		givenProjects(List.of(), 0);
		given(reports.recentAnalyses(any(ProjectActor.class), anyInt())).willReturn(List.of());

		mvc.perform(get("/dashboard"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("No projects yet")))
			.andExpect(content().string(containsString("href=\"/projects/new\"")))
			.andExpect(content().string(containsString("No scans to show")))
			.andExpect(content().string(containsString("No decisions yet")));
	}

	@Test
	@WithMockUser(username = "9", roles = "BUYER")
	void reviewersDoNotSeeTheAddProjectAction() throws Exception {
		givenProjects(List.of(), 0);
		given(reports.recentAnalyses(any(ProjectActor.class), anyInt())).willReturn(List.of());

		mvc.perform(get("/dashboard"))
			.andExpect(status().isOk())
			.andExpect(content().string(not(containsString("href=\"/projects/new\""))));
	}

	@Test
	void labelsSampleDataWhenTheSourceIsASampleSource() throws Exception {
		givenProjects(List.of(), 0);
		given(reports.recentAnalyses(any(ProjectActor.class), anyInt())).willReturn(List.of());
		given(reports.sampleData()).willReturn(true);

		mvc.perform(get("/dashboard"))
			.andExpect(content().string(containsString("Sample data")));
	}

	@Test
	@WithMockUser(username = "not-a-number", roles = "SELLER")
	void sessionWithoutNumericUserIdIsForbidden() throws Exception {
		mvc.perform(get("/dashboard"))
			.andExpect(status().isForbidden());
	}
}
