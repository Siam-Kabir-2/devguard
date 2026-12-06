package com.devguard.analysis;

import com.devguard.analysis.AnalysisResult.VulnerabilityItem;
import com.devguard.securityscan.DependencyScanResult;
import com.devguard.securityscan.DependencyScanner;
import com.devguard.securityscan.VulnerabilityFinding;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** Strategy adapter bridging issue #8's {@link DependencyScanner} into the shared analysis pipeline. */
@Component
public class DependencyAnalysisStrategy implements AnalysisStrategy {

	private final DependencyScanner scanner;
	private final Clock clock;

	@Autowired
	public DependencyAnalysisStrategy(DependencyScanner scanner) {
		this(scanner, Clock.systemUTC());
	}

	DependencyAnalysisStrategy(DependencyScanner scanner, Clock clock) {
		this.scanner = scanner;
		this.clock = clock;
	}

	@Override
	public ScanType scanType() {
		return ScanType.DEPENDENCY;
	}

	@Override
	public AnalysisResult execute(ScanContext context) {
		Instant startedAt = clock.instant();
		DependencyScanResult raw = scanner.scan(context.workspaceRoot(), context.commitSha());
		Instant completedAt = clock.instant();

		ScanOutcome outcome = switch (raw.outcome()) {
			case SUCCESS -> ScanOutcome.SUCCESS;
			case PARTIAL -> ScanOutcome.PARTIAL;
			case UNSUPPORTED -> ScanOutcome.UNSUPPORTED;
			case FAILED -> ScanOutcome.FAILED;
		};
		List<VulnerabilityItem> items = deduplicateFindings(raw.findings());
		DependencyScanResult.Coverage cov = raw.coverage();
		String coverageSummary = truncate(String.format(
				"Direct declarations: %d, supported: %d, checked: %d, unresolved: %d",
				cov.directDeclarations(), cov.supportedCoordinates(), cov.checkedCoordinates(),
				cov.unresolvedDeclarations()), 400);
		String reasonText = raw.reasonCodes().isEmpty() ? null : String.join(", ", raw.reasonCodes());
		String note = buildNote(outcome, items.size(), cov, reasonText);
		String failureCode = outcome == ScanOutcome.SUCCESS ? null
				: raw.reasonCodes().stream().findFirst().orElse("DEPENDENCY_INCOMPLETE");

		return new AnalysisResult(
				ScanType.DEPENDENCY,
				outcome,
				"OSV",
				"v1",
				items.size(),
				note,
				coverageSummary,
				truncate(failureCode, 64),
				startedAt,
				completedAt,
				items,
				List.of(),
				List.of());
	}

	private static List<VulnerabilityItem> deduplicateFindings(List<VulnerabilityFinding> findings) {
		Map<String, VulnerabilityItem> unique = new LinkedHashMap<>();
		for (VulnerabilityFinding finding : findings) {
			String pkg = finding.coordinate().groupId() + ":" + finding.coordinate().artifactId();
			String version = finding.coordinate().version();
			String key = pkg + "|" + version + "|" + finding.advisoryId();
			String refUrl = finding.references().stream()
					.map(ref -> ref.url().toString())
					.findFirst()
					.orElse(null);
			String fixed = finding.fixedVersions().isEmpty() ? null : String.join(", ", finding.fixedVersions());
			unique.putIfAbsent(key, new VulnerabilityItem(
					truncate(pkg, 255),
					truncate(version, 120),
					truncate(finding.advisoryId(), 80),
					finding.severity().level().name(),
					finding.severity().score(),
					truncate(finding.summary(), 500),
					truncate(fixed, 300),
					truncate(refUrl, 500)));
		}
		return List.copyOf(unique.values());
	}

	private static String buildNote(ScanOutcome outcome, int findingCount, DependencyScanResult.Coverage cov,
			String reasonText) {
		if (outcome == ScanOutcome.SUCCESS) {
			return findingCount == 0
					? "All " + cov.checkedCoordinates() + " supported Maven dependency coordinate(s) checked with OSV; no active advisories found."
					: "All " + cov.checkedCoordinates() + " supported Maven dependency coordinate(s) checked; " + findingCount + " advisory match(es) found.";
		}
		if (outcome == ScanOutcome.UNSUPPORTED) {
			return truncate("Dependency scan unsupported for this snapshot (" + nonBlank(reasonText, "no supported Maven coordinates") + ").", 300);
		}
		if (outcome == ScanOutcome.PARTIAL) {
			return truncate("Dependency coverage is partial (" + nonBlank(reasonText, "incomplete OSV checks") + ").", 300);
		}
		return truncate("Dependency scan failed (" + nonBlank(reasonText, "OSV unavailable") + ").", 300);
	}

	private static String nonBlank(String value, String fallback) {
		return value == null || value.isBlank() ? fallback : value;
	}

	private static String truncate(String value, int max) {
		if (value == null) {
			return null;
		}
		return value.length() <= max ? value : value.substring(0, max);
	}
}
