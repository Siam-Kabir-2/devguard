package com.devguard.analysis;

import com.devguard.pipeline.PipelineEvidence;
import com.devguard.pipeline.PipelineOutcome;
import com.devguard.pipeline.PipelineStatusProvider;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** Strategy adapter bridging issue #7's {@link PipelineStatusProvider} into the shared analysis pipeline. */
@Component
public class PipelineAnalysisStrategy implements AnalysisStrategy {

	private final PipelineStatusProvider provider;
	private final Clock clock;

	@Autowired
	public PipelineAnalysisStrategy(PipelineStatusProvider provider) {
		this(provider, Clock.systemUTC());
	}

	PipelineAnalysisStrategy(PipelineStatusProvider provider, Clock clock) {
		this.provider = provider;
		this.clock = clock;
	}

	@Override
	public ScanType scanType() {
		return ScanType.PIPELINE;
	}

	@Override
	public AnalysisResult execute(ScanContext context) {
		Instant startedAt = clock.instant();
		PipelineEvidence evidence = provider.fetchWorkflowEvidence(context.repository(), context.commitSha());
		Instant completedAt = evidence.checkedAt() != null ? evidence.checkedAt() : clock.instant();

		ScanOutcome outcome = mapOutcome(evidence);
		String coverageSummary = "Matched workflow runs for commit " + context.commitSha() + ": " + evidence.runs().size();
		return new AnalysisResult(
				ScanType.PIPELINE,
				outcome,
				"GitHub Actions",
				"REST v2022-11-28",
				evidence.runs().size(),
				truncate(evidence.summary(), 300),
				truncate(coverageSummary, 400),
				truncate(evidence.failureCode(), 64),
				startedAt,
				completedAt,
				List.of(),
				List.of(),
				evidence.runs());
	}

	private static ScanOutcome mapOutcome(PipelineEvidence evidence) {
		if (evidence.outcome() == PipelineOutcome.SUCCESS) {
			return ScanOutcome.SUCCESS;
		}
		if (evidence.outcome() == PipelineOutcome.PARTIAL) {
			return ScanOutcome.PARTIAL;
		}
		if (evidence.outcome() == PipelineOutcome.UNKNOWN) {
			return evidence.runs().isEmpty() ? ScanOutcome.UNSUPPORTED : ScanOutcome.PARTIAL;
		}
		return ScanOutcome.FAILED;
	}

	private static String truncate(String value, int max) {
		if (value == null) {
			return null;
		}
		return value.length() <= max ? value : value.substring(0, max);
	}
}
