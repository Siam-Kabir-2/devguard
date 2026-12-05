package com.devguard.analysis;

import com.devguard.reportview.Decision;
import com.devguard.reportview.ScanStatus;
import java.time.Instant;

/**
 * Domain event published when an analysis run reaches a terminal state; consumed after transaction
 * commit by audit listeners so listener errors never roll back persisted assessment data.
 */
public record AnalysisCompletedEvent(
		long analysisRunId,
		long projectId,
		long actorId,
		ScanStatus status,
		Decision decision,
		String failureCode,
		Instant occurredAt) {
}
