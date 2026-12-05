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

/** Renders the real templates with the sample scans (fixtures profile) through the real security chain. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({ "starter", "fixtures" })
@WithMockUser(username = "7", roles = "SELLER")
class ReportPageControllerTest {

	private static final String READY_SHA = "a1".repeat(20);

	@Autowired
	private MockMvc mvc;

	@Test
	void readyReportShowsDecisionGatesShaTabsAndSafeLinks() throws Exception {
		mvc.perform(get("/analyses/1/report"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("data-decision=\"READY\"")))
			.andExpect(content().string(containsString("Critical advisories")))
			.andExpect(content().string(containsString(READY_SHA)))
			.andExpect(content().string(containsString("href=\"https://github.com/acme/shop/commit/" + READY_SHA + "\"")))
			.andExpect(content().string(containsString("id=\"tab-osv\"")))
			.andExpect(content().string(containsString("id=\"tab-pmd\"")))
			.andExpect(content().string(containsString("id=\"tab-actions\"")))
			.andExpect(content().string(containsString("href=\"https://osv.dev/vulnerability/GHSA-xxxx-yyyy-zzzz\"")))
			.andExpect(content().string(containsString("rel=\"noopener noreferrer\"")))
			.andExpect(content().string(containsString("Sample data")))
			.andExpect(content().string(containsString("/js/analysis-status.js")))
			.andExpect(content().string(containsString("name=\"_csrf\"")));
	}

	@Test
	void notReadyReportExplainsTheFailedGate() throws Exception {
		mvc.perform(get("/analyses/2/report"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("data-decision=\"NOT_READY\"")))
			.andExpect(content().string(containsString("1 required gate(s) failed.")))
			.andExpect(content().string(containsString("Fail")));
	}

	@Test
	void missingCiEvidenceIsIncompleteAndNotEvaluatedNeverReady() throws Exception {
		mvc.perform(get("/analyses/3/report"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("data-decision=\"INCOMPLETE\"")))
			.andExpect(content().string(not(containsString("data-decision=\"READY\""))))
			.andExpect(content().string(containsString("The CI check was not evaluated.")))
			.andExpect(content().string(containsString("No completed workflow run was found for this commit.")))
			.andExpect(content().string(containsString("not evaluated")));
	}

	@Test
	void partialScanShowsWarningAndIsNeverReady() throws Exception {
		mvc.perform(get("/analyses/4/report"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("Some evidence is missing.")))
			.andExpect(content().string(containsString("Partial coverage.")))
			.andExpect(content().string(containsString("1 of 24 Java files could not be parsed")))
			.andExpect(content().string(containsString("data-decision=\"INCOMPLETE\"")))
			.andExpect(content().string(not(containsString("data-decision=\"READY\""))));
	}

	@Test
	void runningScanShowsPollingHooksAndNoDecisionOrEvidence() throws Exception {
		mvc.perform(get("/analyses/5/report"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("data-analysis-status")))
			.andExpect(content().string(containsString("data-status-url=\"/api/v1/analyses/5\"")))
			.andExpect(content().string(containsString("data-current-status=\"RUNNING\"")))
			.andExpect(content().string(containsString("No decision is available yet.")))
			.andExpect(content().string(not(containsString("data-decision="))))
			.andExpect(content().string(not(containsString("id=\"tab-osv\""))))
			.andExpect(content().string(not(containsString("data-start-scan"))));
	}

	@Test
	void queuedScanIsNotPinnedAndHasNoDecision() throws Exception {
		mvc.perform(get("/analyses/6/report"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("Scan queued")))
			.andExpect(content().string(containsString("Not pinned yet")))
			.andExpect(content().string(containsString("data-current-status=\"QUEUED\"")))
			.andExpect(content().string(not(containsString("data-decision="))));
	}

	@Test
	void failedScanShowsSafeMessageAndNoDecisionOrFindings() throws Exception {
		mvc.perform(get("/analyses/7/report"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("The scan could not produce a reliable analysis.")))
			.andExpect(content().string(containsString("The source for this commit could not be downloaded.")))
			.andExpect(content().string(not(containsString("data-decision="))))
			.andExpect(content().string(not(containsString("No findings"))))
			.andExpect(content().string(not(containsString("id=\"tab-osv\""))))
			.andExpect(content().string(not(containsString("data-analysis-status"))))
			.andExpect(content().string(containsString("data-start-scan")));
	}

	@Test
	void scannerTextIsEscapedAndUnsafeLinksAreNotLinked() throws Exception {
		mvc.perform(get("/analyses/8/report"))
			.andExpect(status().isOk())
			.andExpect(content().string(not(containsString("<script>alert('x')</script>"))))
			.andExpect(content().string(not(containsString("<script>alert('summary')</script>"))))
			.andExpect(content().string(not(containsString("<img src=x onerror"))))
			.andExpect(content().string(not(containsString("<b>bold</b>"))))
			.andExpect(content().string(not(containsString("href=\"javascript:"))))
			.andExpect(content().string(containsString("&lt;script&gt;")));
	}

	@Test
	void unknownReportIsAnHonestNotFoundPage() throws Exception {
		mvc.perform(get("/analyses/999/report"))
			.andExpect(status().isNotFound())
			.andExpect(content().string(containsString("We couldn't find that page")));
	}

	@Test
	void runAgainButtonDependsOnPermission() throws Exception {
		mvc.perform(get("/analyses/1/report"))
			.andExpect(content().string(containsString("data-start-scan")))
			.andExpect(content().string(containsString("data-start-url=\"/api/v1/projects/1/analyses\"")));
	}

	@Test
	@WithMockUser(username = "9", roles = "BUYER")
	void reviewersCanReadButNotRunScans() throws Exception {
		mvc.perform(get("/analyses/1/report"))
			.andExpect(status().isOk())
			.andExpect(content().string(not(containsString("data-start-scan"))));
	}

	@Test
	@WithAnonymousUser
	void anonymousUsersAreSentToSignIn() throws Exception {
		mvc.perform(get("/analyses/1/report"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/login"));
	}
}
