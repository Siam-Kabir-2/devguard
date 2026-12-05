package com.devguard.reportview;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({ "starter", "fixtures" })
@WithMockUser(username = "7", roles = "SELLER")
class ScanHistoryPageTest {

	@Autowired
	private MockMvc mvc;

	@Test
	void listsScansWithStatusDecisionAndLinksToReports() throws Exception {
		mvc.perform(get("/projects/1/analyses"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("<h1>Scan history</h1>")))
			.andExpect(content().string(containsString("href=\"/analyses/8/report\"")))
			.andExpect(content().string(containsString("href=\"/analyses/1/report\"")))
			.andExpect(content().string(containsString("Not ready")))
			.andExpect(content().string(containsString("Incomplete")))
			.andExpect(content().string(containsString("Queued")))
			.andExpect(content().string(containsString("Failed")))
			.andExpect(content().string(containsString("Sample data")));
	}

	@Test
	void scansWithoutAFinalResultShowNoDecision() throws Exception {
		mvc.perform(get("/projects/1/analyses"))
			.andExpect(content().string(containsString("No decision yet")));
	}

	@Test
	void sellerSeesRunScanButtonWithApiUrl() throws Exception {
		mvc.perform(get("/projects/1/analyses"))
			.andExpect(content().string(containsString("data-start-scan")))
			.andExpect(content().string(containsString("data-start-url=\"/api/v1/projects/1/analyses\"")))
			.andExpect(content().string(containsString("/js/analysis-status.js")));
	}

	@Test
	@WithMockUser(username = "9", roles = "BUYER")
	void reviewerSeesHistoryWithoutTheRunButton() throws Exception {
		mvc.perform(get("/projects/1/analyses"))
			.andExpect(status().isOk())
			.andExpect(content().string(not(containsString("data-start-scan"))));
	}

	@Test
	void projectsWithoutScansOrAccessAreNotFound() throws Exception {
		mvc.perform(get("/projects/2/analyses"))
			.andExpect(status().isNotFound())
			.andExpect(content().string(containsString("We couldn't find that page")));
	}

	@Test
	void pageParameterBeyondTheEndShowsAnEmptyHistoryNotAnError() throws Exception {
		mvc.perform(get("/projects/1/analyses").param("page", "50"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("No scans yet")));
	}

	@Test
	@WithAnonymousUser
	void anonymousUsersAreSentToSignIn() throws Exception {
		mvc.perform(get("/projects/1/analyses"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/login"));
	}
}
