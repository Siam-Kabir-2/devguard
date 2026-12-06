package com.devguard.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import com.devguard.pipeline.PipelineEvidence;
import com.devguard.pipeline.PipelineOutcome;
import com.devguard.pipeline.PipelineStatusProvider;
import com.devguard.pipeline.WorkflowRunEvidence;
import com.devguard.policy.PolicySnapshot;
import com.devguard.project.GitHubRepository;
import com.devguard.qualityscan.CodeQualityProvider;
import com.devguard.qualityscan.QualityCoverage;
import com.devguard.qualityscan.QualityFinding;
import com.devguard.qualityscan.QualityScanOutcome;
import com.devguard.qualityscan.QualityScanResult;
import com.devguard.qualityscan.QualityToolInfo;
import com.devguard.securityscan.DependencyScanResult;
import com.devguard.securityscan.DependencyScanner;
import com.devguard.securityscan.MavenCoordinate;
import com.devguard.securityscan.MavenPomDependencyReader;
import com.devguard.securityscan.VulnerabilityFinding;
import com.devguard.securityscan.VulnerabilityProvider;
import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AnalysisStrategiesTest {

	private static final String SHA = "0123456789abcdef0123456789abcdef01234567";
	private static final Instant NOW = Instant.parse("2026-12-06T00:00:00Z");
	private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

	@TempDir
	Path workspace;

	@Mock
	private VulnerabilityProvider vulnerabilityProvider;

	@Mock
	private CodeQualityProvider qualityProvider;

	@Mock
	private PipelineStatusProvider pipelineProvider;

	@Test
	void dependencyStrategyMapsAndDeduplicatesFindings() throws Exception {
		java.nio.file.Files.writeString(workspace.resolve("pom.xml"), """
				<project>
				  <modelVersion>4.0.0</modelVersion>
				  <groupId>com.example</groupId>
				  <artifactId>app</artifactId>
				  <version>1.0.0</version>
				  <dependencies>
				    <dependency>
				      <groupId>org.example</groupId>
				      <artifactId>lib</artifactId>
				      <version>1.0.0</version>
				    </dependency>
				  </dependencies>
				</project>
				""");
		MavenCoordinate coord = new MavenCoordinate("org.example", "lib", "1.0.0");
		VulnerabilityFinding finding = new VulnerabilityFinding(
				coord, "GHSA-1111-2222-3333", List.of(), "Critical issue",
				new VulnerabilityFinding.Severity(VulnerabilityFinding.Level.CRITICAL, 9.8, "3.1", "vec", "OSV"),
				List.of("1.0.0"), List.of(), List.of("1.0.1"),
				List.of(new VulnerabilityFinding.Reference("ADVISORY", URI.create("https://osv.dev/vuln/GHSA-1111-2222-3333"))));
		given(vulnerabilityProvider.lookup(Set.of(coord)))
				.willReturn(new VulnerabilityProvider.Lookup(Set.of(coord), List.of(finding, finding), Set.of(), 0));

		DependencyScanner scanner = new DependencyScanner(new MavenPomDependencyReader(), vulnerabilityProvider);
		DependencyAnalysisStrategy strategy = new DependencyAnalysisStrategy(scanner, CLOCK);

		AnalysisResult result = strategy.execute(context());

		assertThat(result.scanType()).isEqualTo(ScanType.DEPENDENCY);
		assertThat(result.outcome()).isEqualTo(ScanOutcome.SUCCESS);
		assertThat(result.vulnerabilities()).hasSize(1);
		assertThat(result.criticalVulnerabilityCount()).isEqualTo(1);
	}

	@Test
	void qualityStrategyCountsMajorFindingsWithPriorityAtMostTwo() {
		QualityScanResult pmdResult = new QualityScanResult(
				QualityScanOutcome.SUCCESS,
				List.of(
						new QualityFinding("src/A.java", "HardCodedCryptoKey", 10, 1, "Hardcoded key"),
						new QualityFinding("src/B.java", "EmptyCatchBlock", 20, 2, "Empty catch"),
						new QualityFinding("src/C.java", "UnusedLocalVariable", 30, 3, "Unused local")),
				new QualityCoverage(3, 3, 0, 0, 3, false),
				new QualityToolInfo("PMD", "7.29.0", "rulesets/devguard/java.xml#1"),
				NOW, NOW.plusSeconds(1), null);
		given(qualityProvider.analyze(workspace)).willReturn(pmdResult);

		AnalysisResult result = new QualityAnalysisStrategy(qualityProvider).execute(context());

		assertThat(result.scanType()).isEqualTo(ScanType.QUALITY);
		assertThat(result.outcome()).isEqualTo(ScanOutcome.SUCCESS);
		assertThat(result.totalCount()).isEqualTo(3);
		assertThat(result.majorQualityCount()).isEqualTo(2);
	}

	@Test
	void qualityStrategyCarriesUncappedMajorCountWhenFindingsAreTruncated() {
		// Display list truncated to 2 major findings while PMD reported 4 major findings in total.
		QualityScanResult truncatedPmd = new QualityScanResult(
				QualityScanOutcome.SUCCESS,
				List.of(
						new QualityFinding("src/A.java", "HardCodedCryptoKey", 10, 1, "Key 1"),
						new QualityFinding("src/B.java", "EmptyCatchBlock", 20, 2, "Catch 2")),
				new QualityCoverage(4, 4, 0, 0, 4, 4, true),
				new QualityToolInfo("PMD", "7.29.0", "rulesets/devguard/java.xml#1"),
				NOW, NOW.plusSeconds(1), null);
		given(qualityProvider.analyze(workspace)).willReturn(truncatedPmd);

		AnalysisResult qualityResult = new QualityAnalysisStrategy(qualityProvider).execute(context());
		assertThat(qualityResult.majorQualityCount()).isEqualTo(4);

		// Retained list (2) <= maxMajor (3) and total (4) <= maxTotal (10), yet uncapped major (4) > 3 => NOT_READY.
		AnalysisResult depOk = new AnalysisResult(ScanType.DEPENDENCY, ScanOutcome.SUCCESS, "OSV", "v1", 0,
				"ok", "1", null, NOW, NOW, List.of(), List.of(), List.of());
		AnalysisResult pipeOk = new AnalysisResult(ScanType.PIPELINE, ScanOutcome.SUCCESS, "CI", "1", 1,
				"ok", "1", null, NOW, NOW, List.of(), List.of(),
				List.of(new WorkflowRunEvidence(1L, "CI", SHA, "completed", "success",
						"https://github.com/octo/demo/actions/runs/1", NOW, NOW)));
		PolicySnapshot policy = new PolicySnapshot(1L, "Cap Check v1", 0, 2, 3, 10, true);
		com.devguard.policy.ReleaseAssessment assessment = new com.devguard.policy.ReleasePolicyEvaluator()
				.evaluate(policy, AnalysisFacade.toEvaluationInput(List.of(depOk, qualityResult, pipeOk)));

		assertThat(assessment.decision()).isEqualTo(com.devguard.reportview.Decision.NOT_READY);
	}

	@Test
	void pipelineStrategyMapsUnknownNoRunsToUnsupportedAndInProgressToPartial() {
		given(pipelineProvider.fetchWorkflowEvidence(new GitHubRepository("octo", "demo"), SHA))
				.willReturn(new PipelineEvidence(SHA, PipelineOutcome.UNKNOWN, List.of(), "NO_WORKFLOW_RUNS", "None", NOW));
		PipelineAnalysisStrategy strategy = new PipelineAnalysisStrategy(pipelineProvider, CLOCK);
		assertThat(strategy.execute(context()).outcome()).isEqualTo(ScanOutcome.UNSUPPORTED);

		WorkflowRunEvidence running = new WorkflowRunEvidence(
				1L, "CI", SHA, "in_progress", null, "https://github.com/octo/demo/actions/runs/1", NOW, null);
		given(pipelineProvider.fetchWorkflowEvidence(new GitHubRepository("octo", "demo"), SHA))
				.willReturn(new PipelineEvidence(SHA, PipelineOutcome.UNKNOWN, List.of(running), "WORKFLOW_IN_PROGRESS", "Running", NOW));
		assertThat(strategy.execute(context()).outcome()).isEqualTo(ScanOutcome.PARTIAL);
	}

	private ScanContext context() {
		return new ScanContext(1L, 2L, 3L, new GitHubRepository("octo", "demo"), "main", SHA, workspace,
				new PolicySnapshot(1L, "Default v1", 0, 2, 5, 10, true), "corr-1");
	}
}
