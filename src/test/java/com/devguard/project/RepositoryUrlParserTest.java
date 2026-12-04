package com.devguard.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class RepositoryUrlParserTest {

	@Test
	void acceptsCanonicalUrl() {
		GitHubRepository repository = RepositoryUrlParser.parse("https://github.com/spring-projects/spring-boot");

		assertThat(repository.owner()).isEqualTo("spring-projects");
		assertThat(repository.name()).isEqualTo("spring-boot");
		assertThat(repository.canonicalUrl()).isEqualTo("https://github.com/spring-projects/spring-boot");
	}

	@Test
	void normalizesCaseGitSuffixTrailingSlashAndWhitespace() {
		GitHubRepository repository = RepositoryUrlParser.parse("  HTTPS://GitHub.com/Acme/Shop.git/  ");

		assertThat(repository.fullName()).isEqualTo("acme/shop");
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {
			"   ",
			"http://github.com/acme/shop",
			"https://gitlab.com/acme/shop",
			"https://www.github.com/acme/shop",
			"https://github.com.evil.example/acme/shop",
			"https://user:pass@github.com/acme/shop",
			"https://github.com:8443/acme/shop",
			"https://github.com/acme/shop?tab=readme",
			"https://github.com/acme/shop#readme",
			"https://github.com/acme",
			"https://github.com/acme/shop/issues",
			"https://github.com/acme//shop",
			"https://github.com/acme/shop//",
			"https://github.com/acme/%2e%2e",
			"https://github.com/acme/..",
			"https://github.com/-acme/shop",
			"ftp://github.com/acme/shop",
			"github.com/acme/shop",
			"not a url"
	})
	void rejectsEverythingElse(String value) {
		assertThatThrownBy(() -> RepositoryUrlParser.parse(value))
			.isInstanceOf(InvalidRepositoryUrlException.class);
	}

	@Test
	void rejectsOverlongUrls() {
		String longName = "a".repeat(250);

		assertThatThrownBy(() -> RepositoryUrlParser.parse("https://github.com/acme/" + longName))
			.isInstanceOf(InvalidRepositoryUrlException.class);
	}
}
