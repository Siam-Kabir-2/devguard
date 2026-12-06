package com.devguard.analysis;

import com.devguard.config.ConditionalOnPersistence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Observer listening for {@link AnalysisCompletedEvent} after commit and recording an audit trail
 * entry. Listener exceptions are logged and isolated so they never affect persisted assessments.
 */
@Component
@Profile("!starter")
@ConditionalOnPersistence
public class AuditEventListener {

	private static final Logger log = LoggerFactory.getLogger(AuditEventListener.class);

	private final AuditEventRepository auditEvents;

	public AuditEventListener(AuditEventRepository auditEvents) {
		this.auditEvents = auditEvents;
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void onAnalysisCompleted(AnalysisCompletedEvent event) {
		try {
			String eventType = "ANALYSIS_" + event.status().name();
			String details = event.decision() != null
					? "Decision: " + event.decision().name()
					: "Failure code: " + (event.failureCode() != null ? event.failureCode() : "UNKNOWN");
			auditEvents.save(new AuditEvent(
					event.actorId(),
					event.projectId(),
					event.analysisRunId(),
					eventType,
					details,
					event.occurredAt()));
		}
		catch (RuntimeException ex) {
			log.warn("Failed to persist audit event for analysis run {}", event.analysisRunId(), ex);
		}
	}
}
