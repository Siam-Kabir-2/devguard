package com.devguard.reportview;

import static org.assertj.core.api.Assertions.assertThat;

import com.devguard.qualityscan.QualityFinding;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The report view must never show an unknown or partial result as green. */
class ReportViewTest {

	private static final Instant NOW = Instant.parse("2026-12-04T10:00:00Z");

	private static final String SHA = "a1".repeat(20);

	private static final List<GateResult> PASSING = List.of(
			new GateResult("critical", "Critical advisories", GateStatus.PASS, "0 found, 0 allowed."),
			new GateResult("ci", "Required CI", GateStatus.PASS, "Succeeded."));

	private static EvidenceSection<VulnerabilityView> osv(EvidenceState state) {
		return new EvidenceSection<>(state, "note", 0, List.of());
	}

	private static EvidenceSection<QualityFinding> pmd(EvidenceState state) {
		return new EvidenceSection<>(state, "note", 0, List.of());
	}

	private static EvidenceSection<WorkflowRunView> actions(EvidenceState state) {
		return new EvidenceSection<>(state, "note", 0, List.of());
	}

	private static ReportView report(ScanStatus status, Decision decision, List<GateResult> gates,
			EvidenceState osv, EvidenceState pmd, EvidenceState actions) {
		return new ReportView(1, 1, "Shop", "https://github.com/acme/shop", status, decision, SHA, "Default v1", NOW,
				NOW, "", true, gates, osv(osv), pmd(pmd), actions(actions));
	}

	@Test
	void keepsReadyOnlyWhenCompletedAndEveryGateAndScannerIsComplete() {
		ReportView view = report(ScanStatus.COMPLETED, Decision.READY, PASSING, EvidenceState.COMPLETE,
				EvidenceState.COMPLETE, EvidenceState.COMPLETE);

		assertThat(view.decision()).isEqualTo(Decision.READY);
	}

	@Test
	void downgradesReadyWhenAGateIsUnknown() {
		List<GateResult> gates = List.of(PASSING.get(0),
				new GateResult("ci", "Required CI", GateStatus.UNKNOWN, "No run found."));

		ReportView view = report(ScanStatus.COMPLETED, Decision.READY, gates, EvidenceState.COMPLETE,
				EvidenceState.COMPLETE, EvidenceState.COMPLETE);

		assertThat(view.decision()).isEqualTo(Decision.INCOMPLETE);
		assertThat(view.getUnknownGateCount()).isEqualTo(1);
	}

	@Test
	void downgradesReadyWhenAnyScannerEvidenceIsPartialOrMissing() {
		assertThat(report(ScanStatus.COMPLETED, Decision.READY, PASSING, EvidenceState.COMPLETE,
				EvidenceState.PARTIAL, EvidenceState.COMPLETE).decision()).isEqualTo(Decision.INCOMPLETE);
		assertThat(report(ScanStatus.COMPLETED, Decision.READY, PASSING, EvidenceState.COMPLETE,
				EvidenceState.COMPLETE, EvidenceState.UNAVAILABLE).decision()).isEqualTo(Decision.INCOMPLETE);
	}

	@Test
	void keepsReadyWhenCiIsOptionalAndWorkflowEvidenceIsUnavailable() {
		ReportView view = new ReportView(1, 1, "Shop", "https://github.com/acme/shop", ScanStatus.COMPLETED,
				Decision.READY, SHA, "Optional CI v1", NOW, NOW, "", true, false, PASSING,
				osv(EvidenceState.COMPLETE), pmd(EvidenceState.COMPLETE), actions(EvidenceState.UNAVAILABLE));

		assertThat(view.decision()).isEqualTo(Decision.READY);
		assertThat(view.withCanStartScan(false).decision()).isEqualTo(Decision.READY);
	}

	@Test
	void downgradesReadyForPartialScansAndForReportsWithoutGates() {
		assertThat(report(ScanStatus.PARTIAL, Decision.READY, PASSING, EvidenceState.COMPLETE,
				EvidenceState.COMPLETE, EvidenceState.COMPLETE).decision()).isEqualTo(Decision.INCOMPLETE);
		assertThat(report(ScanStatus.COMPLETED, Decision.READY, List.of(), EvidenceState.COMPLETE,
				EvidenceState.COMPLETE, EvidenceState.COMPLETE).decision()).isEqualTo(Decision.INCOMPLETE);
	}

	@Test
	void scansWithoutAFinalResultHaveNoDecision() {
		for (ScanStatus status : List.of(ScanStatus.QUEUED, ScanStatus.RUNNING, ScanStatus.FAILED)) {
			assertThat(report(status, Decision.READY, PASSING, EvidenceState.COMPLETE, EvidenceState.COMPLETE,
					EvidenceState.COMPLETE).decision()).isNull();
		}
	}

	@Test
	void aFinishedScanWithoutADecisionIsIncompleteNotReady() {
		ReportView view = report(ScanStatus.COMPLETED, null, PASSING, EvidenceState.COMPLETE,
				EvidenceState.COMPLETE, EvidenceState.COMPLETE);

		assertThat(view.decision()).isEqualTo(Decision.INCOMPLETE);
	}

	@Test
	void keepsNotReadyEvenWhenEvidenceIsMissing() {
		ReportView view = report(ScanStatus.COMPLETED, Decision.NOT_READY, List.of(
				new GateResult("critical", "Critical advisories", GateStatus.FAIL, "1 found, 0 allowed.")),
				EvidenceState.COMPLETE, EvidenceState.UNAVAILABLE, EvidenceState.COMPLETE);

		assertThat(view.decision()).isEqualTo(Decision.NOT_READY);
		assertThat(view.getFailedGateCount()).isEqualTo(1);
	}

	@Test
	void unavailableSectionsNeverCarryACount() {
		EvidenceSection<String> section = new EvidenceSection<>(EvidenceState.UNAVAILABLE, "", 7, List.of("x"));

		assertThat(section.total()).isZero();
		assertThat(section.items()).isEmpty();
		assertThat(section.getCountLabel()).isEqualTo("not evaluated");
		assertThat(section.message()).isNotBlank();
	}

	@Test
	void onlyCompleteSectionsReportACountAndTruncationIsVisible() {
		EvidenceSection<String> complete = EvidenceSection.complete(List.of("a", "b"));
		EvidenceSection<String> partial = EvidenceSection.partial("1 file failed", List.of("a"), 4);

		assertThat(complete.getCountLabel()).isEqualTo("2");
		assertThat(partial.getCountLabel()).isEqualTo("4, partial");
		assertThat(partial.isTruncated()).isTrue();
		assertThat(complete.isTruncated()).isFalse();
	}

	@Test
	void dropsMalformedShasAndBuildsCommitLinksOnlyForGithubRepositories() {
		ReportView good = report(ScanStatus.COMPLETED, Decision.NOT_READY, PASSING, EvidenceState.COMPLETE,
				EvidenceState.COMPLETE, EvidenceState.COMPLETE);
		ReportView bad = new ReportView(1, 1, "Shop", "https://example.com/acme/shop", ScanStatus.COMPLETED,
				Decision.NOT_READY, "not-a-sha", null, NOW, NOW, "", false, PASSING, null, null, null);

		assertThat(good.getShortSha()).isEqualTo("a1a1a1a");
		assertThat(good.getCommitUrl()).isEqualTo("https://github.com/acme/shop/commit/" + SHA);
		assertThat(bad.commitSha()).isNull();
		assertThat(bad.getShortSha()).isNull();
		assertThat(bad.getCommitUrl()).isNull();
		assertThat(bad.policyLabel()).isEqualTo("Not recorded");
		assertThat(bad.vulnerabilities().isUnavailable()).isTrue();
	}

	@Test
	void summariesNeverShowReadyForUnfinishedOrPartialScans() {
		assertThat(new AnalysisSummary(1, 1, "Shop", ScanStatus.PARTIAL, Decision.READY, SHA, NOW, NOW).decision())
			.isEqualTo(Decision.INCOMPLETE);
		assertThat(new AnalysisSummary(1, 1, "Shop", ScanStatus.RUNNING, Decision.READY, SHA, NOW, null).decision())
			.isNull();
		assertThat(new AnalysisSummary(1, 1, "Shop", ScanStatus.COMPLETED, Decision.READY, SHA, NOW, NOW).decision())
			.isEqualTo(Decision.READY);
	}

	@Test
	void linksFromScannersAreKeptOnlyWhenSafe() {
		assertThat(new VulnerabilityView("GHSA-1", "g:a", "1", "high", "s", "javascript:alert(1)").url()).isNull();
		assertThat(new VulnerabilityView("GHSA-1", "g:a", "1", null, "s", "https://osv.dev/vulnerability/GHSA-1").url())
			.isNotNull();
		assertThat(new VulnerabilityView("GHSA-1", "g:a", "1", " ", "s", null).severity()).isEqualTo("UNKNOWN");
		assertThat(new WorkflowRunView("CI", 9, "completed", "success", SHA, "https://evil.example/x", NOW).url())
			.isNull();
		assertThat(new WorkflowRunView("CI", 9, "in_progress", "", SHA, null, null).getResult()).isEqualTo("in_progress");
		assertThat(new WorkflowRunView("CI", 9, "completed", "failure", SHA, null, NOW).getResult()).isEqualTo("failure");
	}
}
