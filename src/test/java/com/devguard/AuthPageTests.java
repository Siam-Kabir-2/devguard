package com.devguard;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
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
class AuthPageTests {

	@Autowired
	private MockMvc mvc;

	@Test
	void rendersSignInFormWithCsrfAndSecurityFieldNames() throws Exception {
		mvc.perform(get("/login"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("action=\"/login\"")))
			.andExpect(content().string(containsString("name=\"username\"")))
			.andExpect(content().string(containsString("name=\"password\"")))
			.andExpect(content().string(containsString("name=\"_csrf\"")));
	}

	@Test
	void showsGenericMessageAfterFailedSignIn() throws Exception {
		mvc.perform(get("/login").param("error", ""))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("Email or password is incorrect.")));
	}

	@Test
	void confirmsSignOut() throws Exception {
		mvc.perform(get("/login").param("logout", ""))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("You have signed out.")));
	}

	@Test
	void rendersRegistrationFormWithoutPrivilegedRoleField() throws Exception {
		mvc.perform(get("/register"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("name=\"email\"")))
			.andExpect(content().string(containsString("name=\"confirmPassword\"")))
			.andExpect(content().string(org.hamcrest.Matchers.not(containsString("name=\"role"))));
	}

	@Test
	@WithMockUser(username = "7")
	void sendsSignedInUsersAwayFromSignIn() throws Exception {
		mvc.perform(get("/login"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/dashboard"));
	}
}
