package com.devguard.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devguard.auth.DevGuardPrincipal;
import jakarta.servlet.http.Cookie;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AuthenticationFlowIT {

	private static final String PASSWORD = "fixture-password-for-auth-flows";
	private static final String ADMIN = "admin-fixture@example.test";
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final Pattern CSRF_FIELD = Pattern.compile("name=\"_csrf\"\\s+value=\"([^\"]+)\"");
	private PostgresTestSchema database;
	private ConfigurableApplicationContext app;
	private MockMvc mvc;

	@BeforeAll
	void startApplication() {
		database = new PostgresTestSchema();
		app = database.startApplication();
		mvc = mvc(app);
		grantFirstAdmin(database, register(ADMIN));
	}

	@AfterAll
	void closeApplication() {
		if (app != null) {
			app.close();
		}
	}

	@Test
	void realHttpFormsIssueCsrfRotateTheSessionAndLogOut() throws Exception {
		int port = app.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
		URI base = URI.create("http://127.0.0.1:" + port);
		CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER);
		try (HttpClient browser = HttpClient.newBuilder().cookieHandler(cookies).build()) {
			HttpResponse<String> registration = sendForm(browser, base, "/register", Map.of());
			assertThat(registration.statusCode()).isEqualTo(200);
			assertThat(registration.headers().allValues("set-cookie"))
				.anyMatch(value -> value.contains("HttpOnly") && value.contains("SameSite=Lax"));
			HttpResponse<String> registered = sendForm(browser, base, "/register", Map.of(
					"_csrf", token(registration.body()), "email", "browser@example.test",
					"password", PASSWORD, "confirmPassword", PASSWORD));
			assertThat(registered.statusCode()).isEqualTo(302);
			assertThat(registered.headers().firstValue("location")).hasValue("/login?registered");

			HttpResponse<String> login = sendForm(browser, base, "/login?registered", Map.of());
			assertThat(login.body()).contains("Account created.");
			String sessionBeforeLogin = sessionId(cookies);
			HttpResponse<String> signedIn = sendForm(browser, base, "/login", Map.of("_csrf", token(login.body()),
					"username", " BROWSER@EXAMPLE.TEST ", "password", PASSWORD));
			assertThat(signedIn.statusCode()).isEqualTo(302);
			assertThat(signedIn.headers().firstValue("location")).hasValue("/dashboard");
			assertThat(sessionId(cookies)).isNotEqualTo(sessionBeforeLogin);

			HttpResponse<String> dashboard = sendForm(browser, base, "/dashboard", Map.of());
			assertThat(dashboard.statusCode()).isEqualTo(200);
			assertThat(dashboard.body()).contains("<h1>Dashboard</h1>");
			HttpResponse<String> logout = sendForm(browser, base, "/logout", Map.of("_csrf", token(dashboard.body())));
			assertThat(logout.statusCode()).isEqualTo(302);
			assertThat(logout.headers().firstValue("location")).hasValue("/login?logout");
			assertThat(sendForm(browser, base, "/api/v1/auth/me", Map.of()).statusCode()).isEqualTo(401);
		}
	}

	@Test
	@ExtendWith(OutputCaptureExtension.class)
	void registrationIgnoresPrivilegedFieldsAndStoresOnlyBcrypt(CapturedOutput output) throws Exception {
		String email = "register@example.test";
		MvcResult result = mvc.perform(post("/api/v1/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON)
			.content(JSON.writeValueAsString(Map.of("email", " REGISTER@Example.Test ", "password", PASSWORD,
				"confirmPassword", PASSWORD, "roles", new String[]{"ADMIN"}, "enabled", false, "id", -7,
				"passwordHash", "untrusted-hash")))).andExpect(status().isCreated()).andReturn();
		UserAccount account = app.getBean(UserAccountRepository.class).lookupByEmail(email).orElseThrow();
		assertThat(account.isEnabled()).isTrue();
		assertThat(account.getRoles()).extracting(Role::getCode).containsExactly(RoleCode.SELLER);
		assertThat(account.getId()).isPositive();
		assertThat(app.getBean(PasswordEncoder.class).matches(PASSWORD, account.passwordHash())).isTrue();
		assertThat(result.getResponse().getContentAsString()).isEmpty();
		assertThat(result.getResponse().getHeader("Location")).isEqualTo("/api/v1/users/" + account.getId());
		mvc.perform(post("/register").with(csrf()).param("email", "binding@example.test")
			.param("password", PASSWORD).param("confirmPassword", PASSWORD).param("roles[0].code", "ADMIN")
			.param("enabled", "false").param("id", "-8"))
			.andExpect(redirectedUrl("/login?registered"));
		UserAccount formAccount = app.getBean(UserAccountRepository.class).lookupByEmail("binding@example.test").orElseThrow();
		assertThat(formAccount.getRoles()).extracting(Role::getCode).containsExactly(RoleCode.SELLER);
		assertThat(formAccount.isEnabled()).isTrue();
		assertThat(output.getAll()).doesNotContain(PASSWORD, account.passwordHash(), "untrusted-hash");
	}

	@Test
	void invalidRegistrationNeverRendersACredential() throws Exception {
		String email = "invalid-form@example.test";
		String invalid = "あ".repeat(25);
		MvcResult result = mvc.perform(post("/register").with(csrf()).param("email", email)
			.param("password", invalid).param("confirmPassword", PASSWORD)).andExpect(status().isOk()).andReturn();
		assertThat(result.getResponse().getContentAsString())
			.contains(email, "72 UTF-8 bytes", "Passwords must match").doesNotContain(invalid, PASSWORD);
		mvc.perform(post("/api/v1/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON)
			.content(JSON.writeValueAsString(Map.of("email", email, "password", invalid, "confirmPassword", invalid))))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
			.andExpect(jsonPath("$.fieldErrors.password").value(PasswordRules.LENGTH_MESSAGE));
		assertThat(app.getBean(UserAccountRepository.class).lookupByEmail(email)).isEmpty();
	}

	@Test
	void exactBcryptByteLimitSignsInAndLongerInputIsRejected() throws Exception {
		String email = "unicode@example.test";
		String password = "あ".repeat(24);
		app.getBean(AccountRegistration.class).register(email, password);
		mvc.perform(post("/login").with(csrf()).param("username", email).param("password", password))
			.andExpect(redirectedUrl("/dashboard"));
		mvc.perform(post("/login").with(csrf()).param("username", email).param("password", password + "a"))
			.andExpect(redirectedUrl("/login?error"));
		mvc.perform(post("/login").with(csrf()).param("username", "missing@example.test").param("password", password))
			.andExpect(redirectedUrl("/login?error"));
	}

	@Test
	void loginStoresOnlyNumericIdentityAndAuthorities() throws Exception {
		String email = "identity@example.test";
		long id = register(email);
		MockHttpSession session = login(mvc, email);
		SecurityContext context = (SecurityContext) session.getAttribute(
				HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
		assertThat(context.getAuthentication().getName()).isEqualTo(Long.toString(id));
		assertThat(context.getAuthentication().getPrincipal()).isInstanceOfSatisfying(DevGuardPrincipal.class, principal -> {
			assertThat(principal.userId()).isEqualTo(id);
			assertThat(principal.authorities()).isEqualTo(Set.of("ROLE_SELLER"));
			assertThat(principal.accountRevision()).isNotNull();
		});
		assertThat(context.getAuthentication().getCredentials()).isNull();
		mvc.perform(get("/api/v1/auth/me").session(session)).andExpect(status().isOk())
			.andExpect(jsonPath("$.userId").value(id)).andExpect(jsonPath("$.authorities[0]").value("ROLE_SELLER"))
			.andExpect(jsonPath("$.password").doesNotExist()).andExpect(jsonPath("$.passwordHash").doesNotExist());
	}

	@Test
	void csrfAndExpiredSessionErrorsRespectTheApiAndMvcContracts() throws Exception {
		mvc.perform(get("/projects")).andExpect(redirectedUrl("/login"));
		mvc.perform(get("/api/v1/auth/me").cookie(new Cookie("JSESSIONID", "expired-test-session")))
			.andExpect(status().isUnauthorized()).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
		mvc.perform(post("/api/v1/projects").cookie(new Cookie("JSESSIONID", "expired-test-session")))
			.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_REJECTED"));
		mvc.perform(post("/api/v1/auth/register")).andExpect(status().isForbidden());
		mvc.perform(post("/register")).andExpect(status().isForbidden());
		mvc.perform(post("/login").param("username", ADMIN).param("password", PASSWORD))
			.andExpect(status().isForbidden());
		MockHttpSession session = login(mvc, ADMIN);
		mvc.perform(post("/api/v1/projects").session(session).with(csrf().useInvalidToken()))
			.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_REJECTED"));
		mvc.perform(get("/api/v1/undocumented").session(session)).andExpect(status().isForbidden());
	}

	@Test
	void apiRequestsDoNotReplaceTheSavedBrowserDestinationAndLogoutRequiresPost() throws Exception {
		MockHttpSession session = new MockHttpSession();
		mvc.perform(get("/projects").session(session)).andExpect(redirectedUrl("/login"));
		mvc.perform(get("/api/v1/auth/me").session(session)).andExpect(status().isUnauthorized());
		mvc.perform(post("/login").session(session).with(csrf()).param("username", ADMIN).param("password", PASSWORD))
			.andExpect(redirectedUrl("http://localhost/projects?continue"));
		mvc.perform(get("/logout").session(session)).andExpect(status().isForbidden());
		mvc.perform(post("/logout").session(session)).andExpect(status().isForbidden());
		mvc.perform(get("/api/v1/auth/me").session(session)).andExpect(status().isOk());
		mvc.perform(post("/logout").session(session).with(csrf())).andExpect(redirectedUrl("/login?logout"));
		assertThat(session.isInvalid()).isTrue();
	}

	@Test
	void adminCanManageAccountsAndSellersCannotReadOrAlterThem() throws Exception {
		MockHttpSession admin = login(mvc, ADMIN);
		String sellerEmail = "account-seller@example.test";
		register(sellerEmail);
		MockHttpSession seller = login(mvc, sellerEmail);
		String email = "admin-created-buyer@example.test";
		MvcResult created = mvc.perform(post("/api/v1/users").session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
			.content(JSON.writeValueAsString(Map.of("email", email, "password", PASSWORD, "roles", new String[]{"BUYER"}))))
			.andExpect(status().isCreated()).andExpect(jsonPath("$.email").value(email))
			.andExpect(jsonPath("$.roles[0]").value("BUYER")).andExpect(jsonPath("$.password").doesNotExist())
			.andExpect(jsonPath("$.passwordHash").doesNotExist()).andReturn();
		String account = created.getResponse().getHeader("Location");
		mvc.perform(get(account).session(seller)).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
		mvc.perform(patch(account).session(seller).with(csrf()).contentType(MediaType.APPLICATION_JSON)
			.content("{\"roles\":[\"ADMIN\"]}")).andExpect(status().isForbidden());
		mvc.perform(get("/api/v1/users").session(admin)).andExpect(status().isOk()).andExpect(jsonPath("$.items").isArray());
		mvc.perform(patch(account).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
			.content("{\"displayName\":\"Reviewer\",\"enabled\":false}")).andExpect(status().isOk())
			.andExpect(jsonPath("$.displayName").value("Reviewer")).andExpect(jsonPath("$.enabled").value(false));
		mvc.perform(get(account).session(admin)).andExpect(status().isOk());
		mvc.perform(get("/api/v1/users/-1").session(admin)).andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));
	}

	@Test
	void staleSessionsCannotRetainAdminAccessOrSurviveAccountDisablement() throws Exception {
		MockHttpSession admin = login(mvc, ADMIN);
		String email = "stale-session@example.test";
		long id = register(email);
		String account = "/api/v1/users/" + id;
		mvc.perform(patch(account).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
			.content("{\"roles\":[\"ADMIN\"]}")).andExpect(status().isOk());
		MockHttpSession staleAdmin = login(mvc, email);
		mvc.perform(get("/api/v1/users").session(staleAdmin)).andExpect(status().isOk());
		mvc.perform(patch(account).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
			.content("{\"roles\":[\"SELLER\"]}")).andExpect(status().isOk());
		mvc.perform(get("/api/v1/users").session(staleAdmin)).andExpect(status().isUnauthorized());
		assertThat(staleAdmin.isInvalid()).isTrue();

		MockHttpSession staleSeller = login(mvc, email);
		mvc.perform(delete(account).session(admin).with(csrf())).andExpect(status().isNoContent());
		mvc.perform(get("/api/v1/auth/me").session(staleSeller)).andExpect(status().isUnauthorized());
		assertThat(staleSeller.isInvalid()).isTrue();
		mvc.perform(post("/login").with(csrf()).param("username", email).param("password", PASSWORD))
			.andExpect(redirectedUrl("/login?error"));
	}

	@Test
	void sessionCannotReturnAfterTheAccountIsDisabledAndReenabledBetweenRequests() throws Exception {
		String email = "reactivated@example.test";
		String account = "/api/v1/users/" + register(email);
		MockHttpSession old = login(mvc, email);
		MockHttpSession admin = login(mvc, ADMIN);
		mvc.perform(delete(account).session(admin).with(csrf())).andExpect(status().isNoContent());
		mvc.perform(patch(account).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
			.content("{\"enabled\":true}")).andExpect(status().isOk());
		mvc.perform(get("/api/v1/auth/me").session(old)).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/v1/auth/me").session(login(mvc, email))).andExpect(status().isOk());
	}

	@Test
	void projectsEnforceOwnershipAndReviewerGrantsAfterRoleChanges() throws Exception {
		String email = "project-owner@example.test";
		long ownerId = register(email);
		MockHttpSession owner = login(mvc, email);
		String reviewerEmail = "project-reviewer@example.test";
		long reviewerId = register(reviewerEmail);
		MockHttpSession admin = login(mvc, ADMIN);
		mvc.perform(patch("/api/v1/users/" + reviewerId).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
			.content("{\"roles\":[\"BUYER\"]}")).andExpect(status().isOk());
		MockHttpSession reviewer = login(mvc, reviewerEmail);
		String project = mvc.perform(post("/api/v1/projects").session(owner).with(csrf()).contentType(MediaType.APPLICATION_JSON)
			.content("{\"repositoryUrl\":\"https://github.com/example/devguard-testing\"}"))
			.andExpect(status().isCreated()).andReturn().getResponse().getHeader("Location");
		mvc.perform(get(project).session(reviewer)).andExpect(status().isNotFound());
		mvc.perform(put(project + "/reviewers/" + reviewerId).session(owner).with(csrf())).andExpect(status().isNoContent());
		mvc.perform(get(project).session(reviewer)).andExpect(status().isOk());
		mvc.perform(patch(project).session(reviewer).with(csrf()).contentType(MediaType.APPLICATION_JSON)
			.content("{\"displayName\":\"Unauthorized rename\"}")).andExpect(status().isForbidden());
		mvc.perform(delete(project + "/reviewers/" + reviewerId).session(admin).with(csrf())).andExpect(status().isNoContent());
		mvc.perform(get(project).session(reviewer)).andExpect(status().isNotFound());
		mvc.perform(patch("/api/v1/users/" + ownerId).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
			.content("{\"roles\":[\"BUYER\"]}")).andExpect(status().isOk());
		mvc.perform(get(project).session(owner)).andExpect(status().isUnauthorized());
		MockHttpSession formerOwner = login(mvc, email);
		mvc.perform(get(project).session(formerOwner)).andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/projects").session(formerOwner)).andExpect(jsonPath("$.totalElements").value(0));
		mvc.perform(get(project).session(admin)).andExpect(status().isOk()).andExpect(jsonPath("$.ownerId").value(ownerId));
		mvc.perform(put(project + "/reviewers/" + ownerId).session(admin).with(csrf())).andExpect(status().isNoContent());
		mvc.perform(get(project).session(formerOwner)).andExpect(status().isOk());
		mvc.perform(delete(project).session(formerOwner).with(csrf())).andExpect(status().isForbidden());
	}

	@Test
	void concurrentDuplicateRegistrationWaitsForTheUniqueConstraintAndReturnsConflict() throws Exception {
		String email = "concurrent-signup@example.test";
		CountDownLatch firstInserted = new CountDownLatch(1);
		CountDownLatch commitFirst = new CountDownLatch(1);
		try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
			var first = threads.submit(() -> transaction(app).execute(transaction -> {
				long id = register(email);
				firstInserted.countDown();
				awaitLatch(commitFirst);
				return id;
			}));
			try {
				awaitLatch(firstInserted);
				var second = threads.submit(() -> mvc.perform(post("/api/v1/auth/register").with(csrf())
					.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(Map.of(
							"email", " CONCURRENT-SIGNUP@EXAMPLE.TEST ", "password", PASSWORD, "confirmPassword", PASSWORD))))
					.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EMAIL_IN_USE")).andReturn());
				awaitBlockedQueries(database, "insert into %.users", 1);
				commitFirst.countDown();
				assertThat(first.get(10, TimeUnit.SECONDS)).isPositive();
				assertThat(second.get(10, TimeUnit.SECONDS).getResponse().getContentAsString()).doesNotContain(PASSWORD);
			}
			finally {
				commitFirst.countDown();
			}
		}
		assertThat(database.jdbc.queryForObject("select count(*) from users where email = ?", Long.class, email)).isEqualTo(1);
	}

	@Test
	void concurrentAdminRemovalsSerializeAndLeaveOneEnabledAdmin() throws Exception {
		PostgresTestSchema isolated = new PostgresTestSchema();
		try (ConfigurableApplicationContext adminApp = isolated.startApplication()) {
			MockMvc adminMvc = mvc(adminApp);
			AccountRegistration accounts = adminApp.getBean(AccountRegistration.class);
			String firstEmail = "primary-admin@example.test";
			String secondEmail = "secondary-admin@example.test";
			long firstId = accounts.register(firstEmail, PASSWORD);
			grantFirstAdmin(isolated, firstId);
			MockHttpSession first = login(adminMvc, firstEmail);
			long secondId = accounts.register(secondEmail, PASSWORD);
			adminMvc.perform(patch("/api/v1/users/" + secondId).session(first).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"ADMIN\"]}")).andExpect(status().isOk());
			MockHttpSession second = login(adminMvc, secondEmail);
			try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
				CountDownLatch adminRowLocked = new CountDownLatch(1);
				CountDownLatch release = new CountDownLatch(1);
				var gate = threads.submit(() -> transaction(adminApp).executeWithoutResult(tx -> {
					adminApp.getBean(RoleRepository.class).lockByCode(RoleCode.ADMIN).orElseThrow();
					adminRowLocked.countDown();
					awaitLatch(release);
				}));
				try {
					awaitLatch(adminRowLocked);
					var disable = threads.submit(() -> adminMvc.perform(delete("/api/v1/users/" + firstId)
						.session(first).with(csrf())).andReturn());
					var demote = threads.submit(() -> adminMvc.perform(patch("/api/v1/users/" + secondId)
						.session(second).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"BUYER\"]}"))
						.andReturn());
					awaitBlockedQueries(isolated, "from %.roles", 2);
					release.countDown();
					gate.get(10, TimeUnit.SECONDS);
					var a = disable.get(10, TimeUnit.SECONDS).getResponse();
					var b = demote.get(10, TimeUnit.SECONDS).getResponse();
					assertThat(List.of(a.getStatus(), b.getStatus())).anyMatch(value -> value == 409)
						.anyMatch(value -> value == 204 || value == 200);
					assertThat(a.getContentAsString() + b.getContentAsString()).contains("LAST_ADMIN");
				}
				finally {
					release.countDown();
				}
			}
			assertThat(adminApp.getBean(UserAccountRepository.class).countEnabledWithRole(RoleCode.ADMIN)).isEqualTo(1);
		}
	}

	private long register(String email) {
		return app.getBean(AccountRegistration.class).register(email, PASSWORD);
	}

	private static void grantFirstAdmin(PostgresTestSchema schema, long id) {
		assertThat(schema.jdbc.update("""
				insert into user_roles (user_id, role_id)
				select ?, id from roles where code = 'ADMIN'
				""", id)).isEqualTo(1);
	}

	private static MockMvc mvc(ConfigurableApplicationContext context) {
		return MockMvcBuilders.webAppContextSetup((WebApplicationContext) context).apply(springSecurity()).build();
	}

	private static MockHttpSession login(MockMvc mvc, String email) throws Exception {
		return (MockHttpSession) mvc.perform(post("/login").with(csrf()).param("username", email)
			.param("password", PASSWORD)).andExpect(redirectedUrl("/dashboard")).andReturn().getRequest().getSession(false);
	}

	private static TransactionTemplate transaction(ConfigurableApplicationContext context) {
		return new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
	}

	private static void awaitBlockedQueries(PostgresTestSchema schema, String query, int count) {
		await().atMost(Duration.ofSeconds(8)).until(() -> schema.jdbc.queryForObject("""
				select count(*) from pg_stat_activity
				where datname = current_database() and wait_event_type = 'Lock' and lower(query) like ?
				""", Integer.class, "%" + query + "%") >= count);
	}

	private static void awaitLatch(CountDownLatch latch) {
		try {
			assertThat(latch.await(15, TimeUnit.SECONDS)).isTrue();
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new AssertionError(ex);
		}
	}

	private static HttpResponse<String> sendForm(HttpClient browser, URI base, String path, Map<String, String> form)
			throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(10));
		if (form.isEmpty()) {
			request.GET();
		}
		else {
			String payload = form.entrySet().stream().map(field -> field.getKey() + "="
					+ URLEncoder.encode(field.getValue(), StandardCharsets.UTF_8)).collect(Collectors.joining("&"));
			request.header("Content-Type", "application/x-www-form-urlencoded")
				.POST(HttpRequest.BodyPublishers.ofString(payload));
		}
		return browser.send(request.build(), HttpResponse.BodyHandlers.ofString());
	}

	private static String sessionId(CookieManager cookies) {
		return cookies.getCookieStore().getCookies().stream().filter(cookie -> cookie.getName().equals("JSESSIONID"))
			.map(HttpCookie::getValue).findFirst().orElseThrow();
	}

	private static String token(String form) {
		var matcher = CSRF_FIELD.matcher(form);
		assertThat(matcher.find()).isTrue();
		return matcher.group(1);
	}
}
