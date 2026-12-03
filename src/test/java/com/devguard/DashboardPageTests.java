package com.devguard;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("starter")
class DashboardPageTests {

	@Autowired
	private MockMvc mvc;

	@Test
	@WithMockUser(username = "7")
	void rendersDashboardWithHonestEmptyStates() throws Exception {
		mvc.perform(get("/dashboard"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("<h1>Dashboard</h1>")))
			.andExpect(content().string(containsString("No scans to show")))
			.andExpect(content().string(containsString("aria-current=\"page\"")));
	}

	@Test
	void requiresSignIn() throws Exception {
		mvc.perform(get("/dashboard"))
			.andExpect(status().is3xxRedirection());
	}
}
