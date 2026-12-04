package com.devguard.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;

/**
 * Route protection for the shared UI. Authentication itself (login processing, registration,
 * user store) is implemented in issue #3; this class only decides which routes need a session.
 */
@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
		return http.authorizeHttpRequests(requests -> requests
				.requestMatchers("/", "/actuator/health", "/login", "/register", "/error",
						"/css/**", "/js/**", "/webjars/**").permitAll()
				.requestMatchers("/dashboard", "/projects", "/projects/**", "/analyses/**", "/api/v1/**")
						.authenticated()
				.anyRequest().denyAll())
			.exceptionHandling(handling -> handling
				// An explicit authenticationEntryPoint would override these mappings, so both are
				// registered as defaults. The first matching mapping wins.
				.defaultAuthenticationEntryPointFor(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
						request -> request.getRequestURI().startsWith("/api/"))
				.defaultAuthenticationEntryPointFor(new LoginUrlAuthenticationEntryPoint("/login"),
						request -> true))
			.build();
	}
}
