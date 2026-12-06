package com.devguard;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("starter")
class UiRouteSecurityTests {

	@Autowired
	private MockMvc mvc;

	@Test
	void redirectsAnonymousPageRequestsToSignIn() throws Exception {
		mvc.perform(get("/dashboard"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/login"));
	}

	@Test
	void answersAnonymousApiRequestsWith401() throws Exception {
		mvc.perform(get("/api/v1/projects"))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void servesComponentStylesheetWithoutSignIn() throws Exception {
		mvc.perform(get("/css/components.css"))
			.andExpect(status().isOk());
	}

	@Test
	void keepsUnlistedRoutesClosed() throws Exception {
		mvc.perform(get("/internal/anything"))
			.andExpect(status().is3xxRedirection());
	}

	@Test
	void starterCannotAuthenticateOrCreateAccounts() throws Exception {
		ResultActions signIn = mvc.perform(post("/login").with(csrf())
			.param("username", "preview@example.test").param("password", "starter-preview"));
		signIn.andExpect(redirectedUrl("/login"));
		mvc.perform(post("/api/v1/auth/register").with(csrf())).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/v1/auth/me")).andExpect(status().isUnauthorized());
	}
}
