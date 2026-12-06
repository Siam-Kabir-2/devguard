package com.devguard.analysis;

import com.devguard.qualityscan.CodeQualityProvider;
import com.devguard.qualityscan.QualityCoverage;
import com.devguard.qualityscan.QualityScanResult;
import java.util.List;
import org.springframework.stereotype.Component;

/** Strategy adapter bridging issue #6's {@link CodeQualityProvider} into the shared analysis pipeline. */
@Component
public class QualityAnalysisStrategy implements AnalysisStrategy {

	private final CodeQualityProvider provider;

	public QualityAnalysisStrategy(CodeQualityProvider provider) {
		this.provider = provider;
	}

	@Override
	public ScanType scanType() {
		return ScanType.QUALITY;
	}

	@Override
	public AnalysisResult execute(ScanContext context) {
		QualityScanResult raw = provider.analyze(context.workspaceRoot());
		ScanOutcome outcome = switch (raw.outcome()) {
			case SUCCESS -> ScanOutcome.SUCCESS;
			case PARTIAL -> ScanOutcome.PARTIAL;
			case UNSUPPORTED -> ScanOutcome.UNSUPPORTED;
			case FAILED -> ScanOutcome.FAILED;
		};
		QualityCoverage cov = raw.coverage();
		String coverageSummary = truncate(String.format(
				"Java files found: %d, analyzed: %d, skipped: %d, processing errors: %d",
				cov.javaFilesFound(), cov.filesAnalyzed(), cov.filesSkipped(), cov.processingErrors()), 400);
		String note = buildNote(outcome, cov, raw.failureCode());
		String toolName = raw.tool() != null ? truncate(raw.tool().name(), 64) : "PMD";
		String toolVersion = raw.tool() != null ? truncate(raw.tool().version(), 64) : null;

		int retainedMajor = (int) raw.findings().stream().filter(f -> f.priority() <= 2).count();
		int majorFindings = Math.max(cov.majorFindings(), retainedMajor);

		return new AnalysisResult(
				ScanType.QUALITY,
				outcome,
				toolName,
				toolVersion,
				cov.totalFindings(),
				majorFindings,
				note,
				coverageSummary,
				truncate(raw.failureCode(), 64),
				raw.startedAt(),
				raw.finishedAt(),
				List.of(),
				raw.findings(),
				List.of());
	}

	private static String buildNote(ScanOutcome outcome, QualityCoverage cov, String failureCode) {
		if (outcome == ScanOutcome.SUCCESS) {
			return cov.totalFindings() == 0
					? "Analyzed " + cov.filesAnalyzed() + " Java file(s) with PMD; no violations found."
					: "Analyzed " + cov.filesAnalyzed() + " Java file(s) with PMD; found " + cov.totalFindings() + " violation(s).";
		}
		if (outcome == ScanOutcome.UNSUPPORTED) {
			return "No Java source files were found in the snapshot for PMD analysis.";
		}
		if (outcome == ScanOutcome.PARTIAL) {
			return truncate("PMD analysis covered " + cov.filesAnalyzed() + " of " + cov.javaFilesFound()
					+ " Java file(s); coverage is partial (" + (failureCode != null ? failureCode : "PARTIAL") + ").", 300);
		}
		return truncate("PMD analysis failed (" + (failureCode != null ? failureCode : "QUALITY_FAILED") + ").", 300);
	}

	private static String truncate(String value, int max) {
		if (value == null) {
			return null;
		}
		return value.length() <= max ? value : value.substring(0, max);
	}
}
