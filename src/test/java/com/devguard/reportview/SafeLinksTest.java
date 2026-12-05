package com.devguard.reportview;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class SafeLinksTest {

	@Test
	void acceptsHttpsLinksOnAllowedHostsAndTheirSubdomains() {
		assertThat(SafeLinks.https("https://osv.dev/vulnerability/GHSA-1234")).isEqualTo("https://osv.dev/vulnerability/GHSA-1234");
		assertThat(SafeLinks.https("https://github.com/acme/shop/actions/runs/9")).isNotNull();
		assertThat(SafeLinks.https("https://nvd.nist.gov/vuln/detail/CVE-2024-1")).isNotNull();
		assertThat(SafeLinks.https("https://api.osv.dev/v1/vulns/X")).isNotNull();
		assertThat(SafeLinks.https("  https://cve.org/CVERecord?id=CVE-2024-1  ")).isNotNull();
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {
			"javascript:alert(1)",
			"data:text/html,<script>alert(1)</script>",
			"http://github.com/acme/shop",
			"https://evil.example/path",
			"https://github.com.evil.example/x",
			"https://notgithub.com/x",
			"https://user:pass@github.com/x",
			"https://github.com:8443/x",
			"https://github.com/a b",
			"https://github.com/a\nb",
			"//github.com/x",
			"/relative/path"
	})
	void rejectsEverythingElse(String value) {
		assertThat(SafeLinks.https(value)).isNull();
	}

	@Test
	void rejectsVeryLongLinks() {
		assertThat(SafeLinks.https("https://github.com/" + "a".repeat(600))).isNull();
	}

	@Test
	void buildsCommitLinksOnlyForCanonicalRepositoriesAndFullShas() {
		String sha = "a1".repeat(20);

		assertThat(SafeLinks.githubCommit("https://github.com/acme/shop", sha))
			.isEqualTo("https://github.com/acme/shop/commit/" + sha);
		assertThat(SafeLinks.githubCommit("https://github.com/acme/shop", "abc123")).isNull();
		assertThat(SafeLinks.githubCommit("https://gitlab.com/acme/shop", sha)).isNull();
		assertThat(SafeLinks.githubCommit("https://github.com/acme/shop/issues", sha)).isNull();
		assertThat(SafeLinks.githubCommit(null, sha)).isNull();
	}
}
