package com.devguard;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("starter")
class DevguardApplicationTests {

	@Autowired
	private MockMvc mvc;

	@Test
	void rendersSharedOverview() throws Exception {
		mvc.perform(get("/"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("<h1>Release overview</h1>")))
			.andExpect(content().string(containsString("href=\"/projects\"")))
			.andExpect(content().string(containsString("href=\"/#reports\"")))
			.andExpect(content().string(containsString("href=\"/#policies\"")))
			.andExpect(content().string(containsString("href=\"/dashboard#dash-scans\">Open recent scans</a>")))
			.andExpect(content().string(not(containsString("No scans to review."))))
			.andExpect(content().string(not(containsString("No release policies configured."))));
	}

	@Test
	void layoutLoadsSharedAssetsAndCollapsibleNavigation() throws Exception {
		mvc.perform(get("/"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("/css/components.css")))
			.andExpect(content().string(containsString("/js/devguard.js")))
			.andExpect(content().string(containsString("aria-controls=\"app-menu\"")))
			.andExpect(content().string(containsString("href=\"/login\"")));
	}

	@Test
	@WithMockUser(username = "7")
	void layoutOffersCsrfProtectedSignOutWhenSignedIn() throws Exception {
		mvc.perform(get("/"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("action=\"/logout\"")))
			.andExpect(content().string(containsString("href=\"/dashboard#dash-scans\">Scan reports</a>")))
			.andExpect(content().string(containsString("name=\"_csrf\"")));
	}

	@Test
	void servesSharedStylesheets() throws Exception {
		mvc.perform(get("/css/devguard.css"))
			.andExpect(status().isOk())
			.andExpect(content().contentTypeCompatibleWith("text/css"));
		mvc.perform(get("/webjars/bootstrap/5.3.8/css/bootstrap.min.css"))
			.andExpect(status().isOk())
			.andExpect(content().contentTypeCompatibleWith("text/css"));
	}

	@Test
	void reportsHealthy() throws Exception {
		mvc.perform(get("/actuator/health"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("UP"));
	}
}
