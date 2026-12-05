package com.devguard.reportview;

import com.devguard.project.ProjectActor;
import com.devguard.qualityscan.QualityFinding;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Sample scans for demos and UI tests. Active only with the {@code fixtures} profile, and every page
 * that uses it shows a "sample data" banner. It does not check project access.
 */
@Component
@Profile("fixtures")
public class FixtureReportViewSource implements ReportViewSource {

	static final long PROJECT_ID = 1;

	private static final String PROJECT_NAME = "Fixture shop";

	private static final String REPOSITORY = "https://github.com/acme/shop";

	private static final Instant BASE = Instant.parse("2026-12-04T09:00:00Z");

	private final List<ReportView> reports = List.of(ready(), notReady(), incomplete(), partial(), running(),
			queued(), failed(), hostileText());

	@Override
	public Optional<ReportView> findReport(ProjectActor actor, long analysisId) {
		return reports.stream()
			.filter(report -> report.analysisId() == analysisId)
			.findFirst()
			.map(report -> report.withCanStartScan(actor.canCreateProjects()));
	}

	@Override
	public Optional<ProjectScans> findProjectScans(ProjectActor actor, long projectId, int page, int size) {
		if (projectId != PROJECT_ID) {
			return Optional.empty();
		}
		List<AnalysisSummary> all = summaries();
		int from = (int) Math.min((long) Math.max(page, 0) * size, all.size());
		int to = Math.min(from + size, all.size());
		return Optional.of(new ProjectScans(PROJECT_ID, PROJECT_NAME, false, actor.canCreateProjects(),
				new ScanPage(all.subList(from, to), page, size, all.size())));
	}

	@Override
	public List<AnalysisSummary> recentAnalyses(ProjectActor actor, int limit) {
		return summaries().stream().limit(Math.max(limit, 0)).toList();
	}

	@Override
	public boolean sampleData() {
		return true;
	}

	List<ReportView> reports() {
		return reports;
	}

	private List<AnalysisSummary> summaries() {
		return reports.stream()
			.sorted(Comparator.comparingLong(ReportView::analysisId).reversed())
			.map(report -> new AnalysisSummary(report.analysisId(), report.projectId(), report.projectName(),
					report.status(), report.decision(), report.commitSha(), report.requestedAt(),
					report.finishedAt()))
			.toList();
	}

	private static String sha(String pair) {
		return pair.repeat(20);
	}

	private static GateResult pass(String id, String label, String reason) {
		return new GateResult(id, label, GateStatus.PASS, reason);
	}

	private static ReportView report(long id, ScanStatus status, Decision decision, String sha, String failure,
			List<GateResult> gates, EvidenceSection<VulnerabilityView> osv, EvidenceSection<QualityFinding> pmd,
			EvidenceSection<WorkflowRunView> actions) {
		Instant requested = BASE.plusSeconds(id * 600);
		Instant finished = status.isActive() ? null : requested.plusSeconds(95);
		return new ReportView(id, PROJECT_ID, PROJECT_NAME, REPOSITORY, status, decision, sha, "Default policy v1",
				requested, finished, failure, false, gates, osv, pmd, actions);
	}

	private static EvidenceSection<WorkflowRunView> ciSuccess(String sha) {
		return EvidenceSection.complete(List.of(new WorkflowRunView("CI", 9001, "completed", "success", sha,
				"https://github.com/acme/shop/actions/runs/9001", BASE.plusSeconds(300))));
	}

	private static List<GateResult> gates(GateStatus critical, String criticalReason, GateStatus pmd,
			String pmdReason, GateStatus ci, String ciReason) {
		return List.of(new GateResult("critical", "Critical advisories", critical, criticalReason),
				pass("high", "High advisories", "1 found, up to 2 allowed."),
				new GateResult("pmd", "PMD major findings", pmd, pmdReason),
				new GateResult("ci", "Required CI build", ci, ciReason));
	}

	private static EvidenceSection<QualityFinding> pmdThree() {
		return EvidenceSection.complete(List.of(
				new QualityFinding("src/main/java/shop/Cart.java", "UnusedLocalVariable", 42, 3,
						"Avoid unused local variables such as 'total'."),
				new QualityFinding("src/main/java/shop/Order.java", "EmptyCatchBlock", 88, 3,
						"Avoid empty catch blocks."),
				new QualityFinding("src/main/java/shop/Price.java", "SimplifyBooleanReturns", 17, 3,
						"This if statement can be replaced by return condition.")));
	}

	private static VulnerabilityView high() {
		return new VulnerabilityView("GHSA-xxxx-yyyy-zzzz", "org.example:parser", "2.3.1", "HIGH",
				"Denial of service through crafted input.", "https://osv.dev/vulnerability/GHSA-xxxx-yyyy-zzzz");
	}

	private static ReportView ready() {
		String sha = sha("a1");
		return report(1, ScanStatus.COMPLETED, Decision.READY, sha, "",
				gates(GateStatus.PASS, "0 found, none allowed.", GateStatus.PASS, "3 found, up to 10 allowed.",
						GateStatus.PASS, "CI succeeded for this commit."),
				EvidenceSection.complete(List.of(high())), pmdThree(), ciSuccess(sha));
	}

	private static ReportView notReady() {
		String sha = sha("b2");
		VulnerabilityView critical = new VulnerabilityView("GHSA-crit-0001-demo", "org.example:core", "1.0.0",
				"CRITICAL", "Remote code execution in the request parser.",
				"https://osv.dev/vulnerability/GHSA-crit-0001-demo");
		return report(2, ScanStatus.COMPLETED, Decision.NOT_READY, sha, "",
				gates(GateStatus.FAIL, "1 found, none allowed.", GateStatus.PASS, "3 found, up to 10 allowed.",
						GateStatus.PASS, "CI succeeded for this commit."),
				EvidenceSection.complete(List.of(critical, high())), pmdThree(), ciSuccess(sha));
	}

	private static ReportView incomplete() {
		String sha = sha("c3");
		return report(3, ScanStatus.COMPLETED, Decision.INCOMPLETE, sha, "",
				gates(GateStatus.PASS, "0 found, none allowed.", GateStatus.PASS, "3 found, up to 10 allowed.",
						GateStatus.UNKNOWN, "No completed workflow run was found for this commit."),
				EvidenceSection.complete(List.of(high())), pmdThree(),
				EvidenceSection.unavailable("No completed workflow run was found for this commit."));
	}

	private static ReportView partial() {
		String sha = sha("d4");
		return report(4, ScanStatus.PARTIAL, Decision.READY, sha, "",
				gates(GateStatus.PASS, "0 found, none allowed.", GateStatus.UNKNOWN,
						"1 of 24 Java files could not be parsed.", GateStatus.PASS, "CI succeeded for this commit."),
				EvidenceSection.complete(List.of(high())),
				EvidenceSection.partial("1 of 24 Java files could not be parsed, so quality results may be incomplete.",
						List.of(new QualityFinding("src/main/java/shop/Cart.java", "UnusedLocalVariable", 42, 3,
								"Avoid unused local variables such as 'total'.")), 1),
				ciSuccess(sha));
	}

	private static ReportView running() {
		return report(5, ScanStatus.RUNNING, null, sha("e5"), "", List.of(),
				EvidenceSection.unavailable("Evidence appears when the scan finishes."),
				EvidenceSection.unavailable("Evidence appears when the scan finishes."),
				EvidenceSection.unavailable("Evidence appears when the scan finishes."));
	}

	private static ReportView queued() {
		return report(6, ScanStatus.QUEUED, null, null, "", List.of(),
				EvidenceSection.unavailable("Waiting for the scan to start."),
				EvidenceSection.unavailable("Waiting for the scan to start."),
				EvidenceSection.unavailable("Waiting for the scan to start."));
	}

	private static ReportView failed() {
		return report(7, ScanStatus.FAILED, null, sha("f6"),
				"The source for this commit could not be downloaded. Try again later.", List.of(),
				EvidenceSection.unavailable(""), EvidenceSection.unavailable(""), EvidenceSection.unavailable(""));
	}

	/** Scanner text that tries to inject markup and a script link: the UI must show it as plain text. */
	private static ReportView hostileText() {
		String sha = sha("a8");
		VulnerabilityView hostile = new VulnerabilityView("GHSA-<b>bold</b>", "org.example:<i>x</i>", "1.0", "HIGH",
				"<script>alert('summary')</script>", "javascript:alert(1)");
		EvidenceSection<QualityFinding> pmd = EvidenceSection.complete(List.of(
				new QualityFinding("src/<img src=x onerror=alert(1)>/A.java", "Rule", 3, 3,
						"<script>alert('x')</script>")));
		return report(8, ScanStatus.COMPLETED, Decision.NOT_READY, sha, "",
				gates(GateStatus.FAIL, "1 found, none allowed.", GateStatus.PASS, "1 found, up to 10 allowed.",
						GateStatus.PASS, "CI succeeded for this commit."),
				EvidenceSection.complete(List.of(hostile)), pmd, ciSuccess(sha));
	}
}
