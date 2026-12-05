package com.devguard.analysis;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Persisted normalized PMD quality finding belonging to a {@code QUALITY} scan result. */
@Entity
@Table(name = "quality_findings")
public class QualityFindingEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "scan_result_id", nullable = false, updatable = false)
	private Long scanResultId;

	@Column(name = "file_path", nullable = false, length = 500)
	private String filePath;

	@Column(name = "rule_id", nullable = false, length = 120)
	private String ruleId;

	@Column(name = "line_number", nullable = false)
	private int lineNumber;

	@Column(nullable = false)
	private int priority;

	@Column(nullable = false, length = 300)
	private String message;

	protected QualityFindingEntity() {
	}

	public QualityFindingEntity(Long scanResultId, String filePath, String ruleId, int lineNumber, int priority,
			String message) {
		this.scanResultId = scanResultId;
		this.filePath = filePath;
		this.ruleId = ruleId;
		this.lineNumber = lineNumber;
		this.priority = priority;
		this.message = message;
	}

	public Long getId() {
		return id;
	}

	public Long getScanResultId() {
		return scanResultId;
	}

	public String getFilePath() {
		return filePath;
	}

	public String getRuleId() {
		return ruleId;
	}

	public int getLineNumber() {
		return lineNumber;
	}

	public int getPriority() {
		return priority;
	}

	public String getMessage() {
		return message;
	}
}
