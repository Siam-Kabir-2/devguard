package com.devguard.user;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

@Entity
@Table(name = "users")
public class UserAccount {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, unique = true, length = 254)
	private String email;

	@JsonIgnore
	@Column(name = "password_hash", nullable = false, length = 255)
	private String passwordHash;

	@Column(name = "display_name", length = 120)
	private String displayName;

	@Column(nullable = false)
	private boolean enabled;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@ManyToMany(fetch = FetchType.LAZY)
	@JoinTable(name = "user_roles", joinColumns = @JoinColumn(name = "user_id"),
			inverseJoinColumns = @JoinColumn(name = "role_id"))
	private Set<Role> roles = new HashSet<>();

	protected UserAccount() {
	}

	public UserAccount(String email, String passwordHash, String displayName, Instant createdAt) {
		this.email = normalizeEmail(email);
		if (passwordHash == null || passwordHash.isBlank()) {
			throw new IllegalArgumentException("An encoded password is required.");
		}
		this.passwordHash = passwordHash;
		this.displayName = displayName;
		this.enabled = true;
		this.createdAt = Objects.requireNonNull(createdAt);
		this.updatedAt = this.createdAt;
	}

	static String normalizeEmail(String email) {
		if (email == null || email.isBlank()) {
			throw new IllegalArgumentException("An email address is required.");
		}
		return email.strip().toLowerCase(Locale.ROOT);
	}

	public void grantRole(Role role, Instant updatedAt) {
		Objects.requireNonNull(role);
		Objects.requireNonNull(updatedAt);
		if (roles.stream().noneMatch(grant -> grant.getCode() == role.getCode())) {
			roles.add(role);
			this.updatedAt = updatedAt;
		}
	}

	void update(String displayName, Boolean enabled, Set<Role> grants, Instant now) {
		if (displayName != null) {
			this.displayName = displayName.isBlank() ? null : displayName.strip();
		}
		if (enabled != null) {
			this.enabled = enabled;
		}
		if (grants != null) {
			roles.retainAll(grants);
			roles.addAll(grants);
		}
		// Preserve a strictly increasing session revision even if writes share a clock tick.
		Instant next = now.truncatedTo(ChronoUnit.MICROS);
		updatedAt = next.isAfter(updatedAt) ? next : updatedAt.plus(1, ChronoUnit.MICROS);
	}

	public Long getId() {
		return id;
	}

	public String getEmail() {
		return email;
	}

	/** For the authentication layer's credential comparison. */
	@JsonIgnore
	public String passwordHash() {
		return passwordHash;
	}

	public String getDisplayName() {
		return displayName;
	}

	public boolean isEnabled() {
		return enabled;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

	public Set<Role> getRoles() {
		return Set.copyOf(roles);
	}
}
