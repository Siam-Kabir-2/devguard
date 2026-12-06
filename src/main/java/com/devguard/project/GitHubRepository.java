package com.devguard.project;

/** Canonical identity of a public GitHub repository. Owner and name are stored in lower case. */
public record GitHubRepository(String owner, String name) {

	public String fullName() {
		return owner + "/" + name;
	}

	public String canonicalUrl() {
		return "https://github.com/" + fullName();
	}
}
