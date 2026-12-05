package com.devguard.config;

import com.devguard.auth.DatabaseAuthenticationProvider;
import com.devguard.auth.DatabaseUserDetailsService;
import com.devguard.auth.SessionAccountFilter;
import com.devguard.user.UserAccountRepository;
import com.devguard.web.ApiProblems;
import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
public class SecurityConfig {

	private static final PathPatternRequestMatcher.Builder PATHS = PathPatternRequestMatcher.withDefaults();
	private static final RequestMatcher API = PATHS.matcher("/api/v1/**");

	@Bean
	PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder();
	}

	@Bean
	@Profile("!starter")
	DatabaseAuthenticationProvider databaseAuthenticationProvider(DatabaseUserDetailsService accounts,
			PasswordEncoder passwords) {
		return new DatabaseAuthenticationProvider(accounts, passwords);
	}

	@Bean
	@Profile("!starter")
	SecurityFilterChain securityFilterChain(HttpSecurity http, JsonMapper json, DatabaseAuthenticationProvider provider,
			UserAccountRepository users) throws Exception {
		configureRoutes(http, json, true);
		return http.authenticationManager(new ProviderManager(provider))
			.addFilterBefore(new SessionAccountFilter(users), CsrfFilter.class)
			.formLogin(login -> login.loginPage("/login").loginProcessingUrl("/login")
				.failureUrl("/login?error").defaultSuccessUrl("/dashboard"))
			.logout(logout -> logout.logoutRequestMatcher(PATHS.matcher(HttpMethod.POST, "/logout"))
				.logoutSuccessUrl("/login?logout").deleteCookies("JSESSIONID"))
			.build();
	}

	@Bean
	@Profile("starter")
	SecurityFilterChain starterSecurityFilterChain(HttpSecurity http, JsonMapper json) throws Exception {
		configureRoutes(http, json, false);
		return http.build();
	}

	private static void configureRoutes(HttpSecurity http, JsonMapper json, boolean accountWrites) throws Exception {
		HttpSessionRequestCache requestCache = new HttpSessionRequestCache();
		requestCache.setRequestMatcher(new OrRequestMatcher(
				PATHS.matcher(HttpMethod.GET, "/dashboard"),
				PATHS.matcher(HttpMethod.GET, "/projects/**"),
				PATHS.matcher(HttpMethod.GET, "/analyses/**")));
		http.authorizeHttpRequests(requests -> {
			requests.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
				.requestMatchers(HttpMethod.GET, "/", "/actuator/health", "/login", "/register",
						"/css/**", "/js/**", "/webjars/**").permitAll()
				.requestMatchers(HttpMethod.HEAD, "/", "/actuator/health",
						"/css/**", "/js/**", "/webjars/**").permitAll();
			if (accountWrites) {
				requests.requestMatchers(HttpMethod.POST, "/login", "/register", "/api/v1/auth/register").permitAll();
			}
			requests.requestMatchers("/api/v1/users", "/api/v1/users/**").hasRole("ADMIN")
				.requestMatchers("/dashboard", "/projects", "/projects/**", "/analyses/**",
						"/api/v1/auth/me", "/api/v1/projects", "/api/v1/projects/**",
						"/api/v1/policies", "/api/v1/policies/**",
						"/api/v1/analyses", "/api/v1/analyses/**",
						"/api/v1/reports", "/api/v1/reports/**").authenticated()
				.anyRequest().denyAll();
		})
			.sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
				.sessionFixation(fixation -> fixation.changeSessionId()))
			.requestCache(cache -> cache.requestCache(requestCache))
			.exceptionHandling(handling -> handling
				.defaultAuthenticationEntryPointFor((request, response, ex) -> ApiProblems.write(json, response,
						HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", "Sign in to continue."), API)
				.defaultAuthenticationEntryPointFor(new LoginUrlAuthenticationEntryPoint("/login"), request -> true)
				.defaultAccessDeniedHandlerFor((request, response, ex) -> {
					if (ex instanceof CsrfException) {
						ApiProblems.write(json, response, HttpStatus.FORBIDDEN, "CSRF_REJECTED",
								"The request has a missing or invalid CSRF token.");
					}
					else {
						ApiProblems.write(json, response, HttpStatus.FORBIDDEN, "ACCESS_DENIED",
								"You do not have access to this operation.");
					}
				}, API));
	}
}
