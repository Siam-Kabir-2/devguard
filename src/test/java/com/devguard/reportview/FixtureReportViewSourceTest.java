package com.devguard.reportview;

import static org.assertj.core.api.Assertions.assertThat;

import com.devguard.project.ProjectActor;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class FixtureReportViewSourceTest {

	private static final ProjectActor SELLER = new ProjectActor(7, Set.of("SELLER"));

	private static final ProjectActor BUYER = new ProjectActor(9, Set.of("BUYER"));

	private final FixtureReportViewSource source = new FixtureReportViewSource();

	@Test
	void coversEveryStatusAndDecisionTheUiMustHandle() {
		List<ReportView> reports = source.reports();

		assertThat(reports).extracting(ReportView::status).contains(ScanStatus.QUEUED, ScanStatus.RUNNING,
				ScanStatus.COMPLETED, ScanStatus.PARTIAL, ScanStatus.FAILED);
		assertThat(reports).extracting(ReportView::decision).contains(Decision.READY, Decision.NOT_READY,
				Decision.INCOMPLETE, (Decision) null);
	}

	@Test
	void everyReadyFixtureIsFullyEvidenced() {
		source.reports().stream().filter(report -> report.decision() == Decision.READY).forEach(report -> {
			assertThat(report.status()).isEqualTo(ScanStatus.COMPLETED);
			assertThat(report.gates()).isNotEmpty().allMatch(gate -> gate.status() == GateStatus.PASS);
			assertThat(report.vulnerabilities().isComplete()).isTrue();
			assertThat(report.quality().isComplete()).isTrue();
			assertThat(report.workflows().isComplete()).isTrue();
		});
	}

	@Test
	void partialScanFixtureIsNeverShownAsReady() {
		ReportView partial = source.findReport(SELLER, 4).orElseThrow();

		assertThat(partial.status()).isEqualTo(ScanStatus.PARTIAL);
		assertThat(partial.decision()).isEqualTo(Decision.INCOMPLETE);
	}

	@Test
	void permissionDependsOnTheRole() {
		assertThat(source.findReport(SELLER, 1).orElseThrow().canStartScan()).isTrue();
		assertThat(source.findReport(BUYER, 1).orElseThrow().canStartScan()).isFalse();
		assertThat(source.findProjectScans(SELLER, 1, 0, 10).orElseThrow().canStartScan()).isTrue();
		assertThat(source.findProjectScans(BUYER, 1, 0, 10).orElseThrow().canStartScan()).isFalse();
	}

	@Test
	void unknownIdsAndProjectsAreNotFound() {
		assertThat(source.findReport(SELLER, 999)).isEmpty();
		assertThat(source.findProjectScans(SELLER, 2, 0, 10)).isEmpty();
	}

	@Test
	void historyIsNewestFirstAndPaged() {
		ScanPage first = source.findProjectScans(SELLER, 1, 0, 3).orElseThrow().scans();
		ScanPage last = source.findProjectScans(SELLER, 1, 2, 3).orElseThrow().scans();

		assertThat(first.items()).extracting(AnalysisSummary::id).containsExactly(8L, 7L, 6L);
		assertThat(first.totalElements()).isEqualTo(8);
		assertThat(first.getTotalPages()).isEqualTo(3);
		assertThat(last.items()).extracting(AnalysisSummary::id).containsExactly(2L, 1L);
	}

	@Test
	void hostileScannerTextStaysInertData() {
		ReportView hostile = source.findReport(SELLER, 8).orElseThrow();

		assertThat(hostile.vulnerabilities().items().get(0).url()).isNull();
		assertThat(hostile.quality().items().get(0).message()).contains("<script>");
		assertThat(source.sampleData()).isTrue();
	}
}
