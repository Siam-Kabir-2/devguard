package com.devguard.policy;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Configurable release readiness policy. Updates create a new immutable version row so historical
 * scans continue referencing the exact policy version evaluated at the time of the run.
 */
@Entity
@Table(name = "release_policies")
public class ReleasePolicy {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, length = 120)
	private String name;

	@Column(nullable = false)
	private int version;

	@Column(name = "max_critical_vulnerabilities", nullable = false)
	private int maxCriticalVulnerabilities;

	@Column(name = "max_high_vulnerabilities", nullable = false)
	private int maxHighVulnerabilities;

	@Column(name = "max_major_quality_issues", nullable = false)
	private int maxMajorQualityIssues;

	@Column(name = "max_total_quality_issues", nullable = false)
	private int maxTotalQualityIssues;

	@Column(name = "require_successful_ci", nullable = false)
	private boolean requireSuccessfulCi;

	@Column(nullable = false)
	private boolean active;

	@Column(name = "is_default", nullable = false)
	private boolean defaultPolicy;

	@Column(name = "created_by", updatable = false)
	private Long createdBy;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected ReleasePolicy() {
	}

	public ReleasePolicy(String name, int version, int maxCriticalVulnerabilities, int maxHighVulnerabilities,
			int maxMajorQualityIssues, int maxTotalQualityIssues, boolean requireSuccessfulCi, boolean active,
			boolean defaultPolicy, Long createdBy, Instant now) {
		this.name = name;
		this.version = version;
		this.maxCriticalVulnerabilities = maxCriticalVulnerabilities;
		this.maxHighVulnerabilities = maxHighVulnerabilities;
		this.maxMajorQualityIssues = maxMajorQualityIssues;
		this.maxTotalQualityIssues = maxTotalQualityIssues;
		this.requireSuccessfulCi = requireSuccessfulCi;
		this.active = active;
		this.defaultPolicy = defaultPolicy;
		this.createdBy = createdBy;
		this.createdAt = now;
		this.updatedAt = now;
	}

	public void deactivate(Instant now) {
		this.active = false;
		this.defaultPolicy = false;
		this.updatedAt = now;
	}

	public void markDefault(boolean isDefault, Instant now) {
		this.defaultPolicy = isDefault;
		this.updatedAt = now;
	}

	public String label() {
		return name + " v" + version;
	}

	public Long getId() {
		return id;
	}

	public String getName() {
		return name;
	}

	public int getVersion() {
		return version;
	}

	public int getMaxCriticalVulnerabilities() {
		return maxCriticalVulnerabilities;
	}

	public int getMaxHighVulnerabilities() {
		return maxHighVulnerabilities;
	}

	public int getMaxMajorQualityIssues() {
		return maxMajorQualityIssues;
	}

	public int getMaxTotalQualityIssues() {
		return maxTotalQualityIssues;
	}

	public boolean isRequireSuccessfulCi() {
		return requireSuccessfulCi;
	}

	public boolean isActive() {
		return active;
	}

	public boolean isDefaultPolicy() {
		return defaultPolicy;
	}

	public Long getCreatedBy() {
		return createdBy;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}
}
