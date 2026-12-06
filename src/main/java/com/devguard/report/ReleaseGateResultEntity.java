package com.devguard.report;

import com.devguard.reportview.GateStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One evaluated policy gate outcome persisted as part of a {@link ReleaseReportEntity}. */
@Entity
@Table(name = "release_gate_results")
public class ReleaseGateResultEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "release_report_id", nullable = false, updatable = false)
	private Long releaseReportId;

	@Column(name = "gate_order", nullable = false)
	private int gateOrder;

	@Column(name = "gate_id", nullable = false, length = 64)
	private String gateId;

	@Column(nullable = false, length = 120)
	private String label;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private GateStatus status;

	@Column(nullable = false, length = 300)
	private String reason;

	protected ReleaseGateResultEntity() {
	}

	public ReleaseGateResultEntity(Long releaseReportId, int gateOrder, String gateId, String label,
			GateStatus status, String reason) {
		this.releaseReportId = releaseReportId;
		this.gateOrder = gateOrder;
		this.gateId = gateId;
		this.label = label;
		this.status = status;
		this.reason = reason;
	}

	public Long getId() {
		return id;
	}

	public Long getReleaseReportId() {
		return releaseReportId;
	}

	public int getGateOrder() {
		return gateOrder;
	}

	public String getGateId() {
		return gateId;
	}

	public String getLabel() {
		return label;
	}

	public GateStatus getStatus() {
		return status;
	}

	public String getReason() {
		return reason;
	}
}
