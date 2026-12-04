package com.devguard.qualityscan;

import com.devguard.qualityscan.PmdRunner.RawPmdReport;
import com.devguard.qualityscan.PmdRunner.RawProcessingError;
import com.devguard.qualityscan.PmdRunner.RawViolation;
import jakarta.annotation.PreDestroy;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Runs the DevGuard PMD rule set over a bounded workspace and normalizes the result.
 *
 * <p>No database transaction is involved. PMD runs on a dedicated daemon thread with a timeout; a
 * run that exceeds it is abandoned (the thread cannot be force-killed) and the worker is replaced,
 * so the next scan is not blocked behind it. Callers should still limit concurrent scans.
 */
@Service
public class PmdCodeQualityProvider implements CodeQualityProvider {

	public static final String QUALITY_WORKSPACE_INVALID = "QUALITY_WORKSPACE_INVALID";

	public static final String QUALITY_NO_JAVA_SOURCE = "QUALITY_NO_JAVA_SOURCE";

	public static final String QUALITY_LIMITS_EXCEEDED = "QUALITY_LIMITS_EXCEEDED";

	public static final String QUALITY_TIMEOUT = "QUALITY_TIMEOUT";

	public static final String QUALITY_INTERRUPTED = "QUALITY_INTERRUPTED";

	public static final String QUALITY_TOOL_ERROR = "QUALITY_TOOL_ERROR";

	public static final String QUALITY_PARTIAL_COVERAGE = "QUALITY_PARTIAL_COVERAGE";

	static final String RULESET = "devguard-java v1";

	private static final Logger log = LoggerFactory.getLogger(PmdCodeQualityProvider.class);

	private static final Comparator<QualityFinding> ORDER = Comparator.comparingInt(QualityFinding::priority)
		.thenComparing(QualityFinding::path)
		.thenComparingInt(QualityFinding::line)
		.thenComparing(QualityFinding::ruleId);

	private final WorkspaceInspector inspector;

	private final PmdRunner runner;

	private final QualityProperties properties;

	private final Clock clock;

	private volatile ExecutorService executor = newExecutor();

	@Autowired
	public PmdCodeQualityProvider(WorkspaceInspector inspector, PmdRunner runner, QualityProperties properties) {
		this(inspector, runner, properties, Clock.systemUTC());
	}

	PmdCodeQualityProvider(WorkspaceInspector inspector, PmdRunner runner, QualityProperties properties,
			Clock clock) {
		this.inspector = inspector;
		this.runner = runner;
		this.properties = properties;
		this.clock = clock;
	}

	@Override
	public QualityScanResult analyze(Path workspace) {
		Instant started = clock.instant();
		WorkspaceInspection inspection;
		try {
			inspection = inspector.inspect(workspace);
		}
		catch (WorkspaceRejectedException ex) {
			return outcome(QualityScanOutcome.FAILED, List.of(), QualityCoverage.empty(), started,
					QUALITY_WORKSPACE_INVALID);
		}
		QualityCoverage found = new QualityCoverage(inspection.javaFilesFound(), 0, inspection.skipped(), 0, 0,
				false);
		if (inspection.javaFilesFound() == 0) {
			return outcome(inspection.walkTruncated() ? QualityScanOutcome.PARTIAL : QualityScanOutcome.UNSUPPORTED,
					List.of(), found, started, QUALITY_NO_JAVA_SOURCE);
		}
		if (inspection.files().isEmpty()) {
			return outcome(QualityScanOutcome.FAILED, List.of(), found, started, QUALITY_LIMITS_EXCEEDED);
		}

		RawPmdReport raw;
		try {
			raw = runWithTimeout(inspection.files());
		}
		catch (TimeoutException ex) {
			resetExecutor();
			return outcome(QualityScanOutcome.FAILED, List.of(), found, started, QUALITY_TIMEOUT);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			return outcome(QualityScanOutcome.FAILED, List.of(), found, started, QUALITY_INTERRUPTED);
		}
		catch (ExecutionException | RuntimeException ex) {
			// Tool messages can contain source text, so only the exception type is logged.
			log.warn("PMD analysis failed: {}", ex.getClass().getSimpleName());
			return outcome(QualityScanOutcome.FAILED, List.of(), found, started, QUALITY_TOOL_ERROR);
		}
		return normalize(inspection, raw, started);
	}

	private QualityScanResult normalize(WorkspaceInspection inspection, RawPmdReport raw, Instant started) {
		Path root = inspection.root();
		List<QualityFinding> all = new ArrayList<>();
		int dropped = 0;
		for (RawViolation violation : raw.violations()) {
			String relative = relativePath(root, violation.absolutePath());
			if (relative == null) {
				dropped++;
				continue;
			}
			all.add(new QualityFinding(relative, violation.ruleName(), violation.line(), violation.priority(),
					violation.message()));
		}
		all.sort(ORDER);
		boolean truncated = all.size() > properties.maxFindings();
		List<QualityFinding> findings = truncated ? all.subList(0, properties.maxFindings()) : all;

		Set<String> failedFiles = new HashSet<>();
		for (RawProcessingError error : raw.processingErrors()) {
			failedFiles.add(error.absolutePath());
		}
		int analyzed = Math.max(0, inspection.files().size() - failedFiles.size());
		QualityCoverage coverage = new QualityCoverage(inspection.javaFilesFound(), analyzed, inspection.skipped(),
				failedFiles.size(), all.size(), truncated);

		boolean partial = !failedFiles.isEmpty() || inspection.skipped() > 0 || inspection.walkTruncated()
				|| dropped > 0;
		return outcome(partial ? QualityScanOutcome.PARTIAL : QualityScanOutcome.SUCCESS, findings, coverage, started,
				partial ? QUALITY_PARTIAL_COVERAGE : null);
	}

	private RawPmdReport runWithTimeout(List<Path> files)
			throws InterruptedException, ExecutionException, TimeoutException {
		Future<RawPmdReport> future = executor.submit(() -> runner.run(files));
		try {
			return future.get(properties.timeout().toMillis(), TimeUnit.MILLISECONDS);
		}
		catch (TimeoutException | InterruptedException ex) {
			future.cancel(true);
			throw ex;
		}
	}

	private static String relativePath(Path root, String absolutePath) {
		try {
			Path file = Path.of(absolutePath).normalize();
			if (!file.startsWith(root)) {
				return null;
			}
			return root.relativize(file).toString().replace('\\', '/');
		}
		catch (InvalidPathException ex) {
			return null;
		}
	}

	private QualityScanResult outcome(QualityScanOutcome outcome, List<QualityFinding> findings,
			QualityCoverage coverage, Instant started, String failureCode) {
		return new QualityScanResult(outcome, findings, coverage,
				new QualityToolInfo("PMD", runner.version(), RULESET), started, clock.instant(), failureCode);
	}

	private synchronized void resetExecutor() {
		executor.shutdownNow();
		executor = newExecutor();
	}

	@PreDestroy
	void shutdown() {
		executor.shutdownNow();
	}

	private static ExecutorService newExecutor() {
		return Executors.newSingleThreadExecutor(task -> {
			Thread thread = new Thread(task, "devguard-pmd");
			thread.setDaemon(true);
			return thread;
		});
	}
}
