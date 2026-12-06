package com.devguard.qualityscan;

import com.devguard.qualityscan.PmdRunner.RawPmdReport;
import com.devguard.qualityscan.PmdRunner.RawProcessingError;
import com.devguard.qualityscan.PmdRunner.RawViolation;
import jakarta.annotation.PreDestroy;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Runs the DevGuard PMD rule set over a bounded workspace and normalizes the result.
 *
 * <h2>Worker lifecycle</h2>
 * PMD runs on a fixed pool of daemon threads ({@link QualityWorkerLimits#maxActive()}) behind a bounded
 * queue. One permit covers every scan that is running or waiting, and there are
 * {@code maxActive + maxPending} permits, so at most {@code maxPending} scans wait while all workers are
 * occupied. A permit is returned <em>only when the scan's task has actually exited</em>.
 *
 * <p>Java cannot force a running thread to stop. {@code Thread.interrupt()} is a request that PMD or
 * the runner may ignore, so a timed-out scan keeps counting as active until its thread really
 * returns. While every worker is occupied, new scans wait in the bounded queue or, when that is full,
 * are answered at once with {@link #QUALITY_BUSY}. No thread or executor is ever added to make room,
 * so repeated timeouts cannot accumulate background workers.
 *
 * <p>Admission is checked before the workspace is inspected, so a caller that would be answered with
 * {@link #QUALITY_BUSY} never reads the filesystem, and at most {@code maxActive + maxPending} callers
 * inspect workspaces at the same time.
 *
 * <p>The caller's timeout covers queue wait plus run time (not workspace inspection). Each scan has a ticket that decides, once,
 * whether its result is delivered. After a timeout the ticket is abandoned, so a result that arrives
 * late is discarded and can never reach this or any later caller.
 *
 * <p>No database transaction is involved.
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

	/** No worker or queue slot is free (or the service is shutting down). Try again later. */
	public static final String QUALITY_BUSY = "QUALITY_BUSY";

	static final String RULESET = "devguard-java v1";

	static final Duration SHUTDOWN_GRACE = Duration.ofMillis(500);

	private static final Logger log = LoggerFactory.getLogger(PmdCodeQualityProvider.class);

	private static final AtomicInteger POOLS = new AtomicInteger();

	private static final Comparator<QualityFinding> ORDER = Comparator.comparingInt(QualityFinding::priority)
		.thenComparing(QualityFinding::path)
		.thenComparingInt(QualityFinding::line)
		.thenComparing(QualityFinding::ruleId);

	private final WorkspaceInspector inspector;

	private final PmdRunner runner;

	private final QualityProperties properties;

	private final Supplier<Duration> timeouts;

	private final Clock clock;

	private final ThreadPoolExecutor executor;

	private final String threadPrefix;

	/** Running or queued scans; a permit is returned only when the task exits or leaves the queue. */
	private final Semaphore capacity;

	private final AtomicInteger active = new AtomicInteger();

	private final AtomicInteger pending = new AtomicInteger();

	private final AtomicInteger discarded = new AtomicInteger();

	public PmdCodeQualityProvider(WorkspaceInspector inspector, PmdRunner runner, QualityProperties properties) {
		this(inspector, runner, properties, QualityWorkerLimits.defaults());
	}

	@Autowired
	public PmdCodeQualityProvider(WorkspaceInspector inspector, PmdRunner runner, QualityProperties properties,
			QualityWorkerLimits limits) {
		this(inspector, runner, properties, limits, properties::timeout, Clock.systemUTC());
	}

	PmdCodeQualityProvider(WorkspaceInspector inspector, PmdRunner runner, QualityProperties properties,
			Clock clock) {
		this(inspector, runner, properties, QualityWorkerLimits.defaults(), properties::timeout, clock);
	}

	PmdCodeQualityProvider(WorkspaceInspector inspector, PmdRunner runner, QualityProperties properties,
			QualityWorkerLimits limits, Supplier<Duration> timeouts, Clock clock) {
		this.inspector = inspector;
		this.runner = runner;
		this.properties = properties;
		this.timeouts = timeouts;
		this.clock = clock;
		int admitted = limits.maxActive() + limits.maxPending();
		this.capacity = new Semaphore(admitted);
		this.threadPrefix = "devguard-pmd-" + POOLS.incrementAndGet() + "-";
		// The queue can never hold more than the admitted scans, so it is bounded and never rejects a scan
		// that holds a permit; scans without a permit are answered with BUSY before they reach it.
		BlockingQueue<Runnable> queue = new ArrayBlockingQueue<>(admitted);
		this.executor = new ThreadPoolExecutor(limits.maxActive(), limits.maxActive(), 60, TimeUnit.SECONDS, queue,
				new WorkerThreads(threadPrefix), new ThreadPoolExecutor.AbortPolicy());
		this.executor.allowCoreThreadTimeOut(true);
	}

	@Override
	public QualityScanResult analyze(Path workspace) {
		Instant started = clock.instant();
		Duration timeout = timeouts.get();

		// Admission comes first: without a permit nothing touches the filesystem. A scan holds its permit
		// while the workspace is inspected, so inspection concurrency is bounded by the same limit as PMD.
		if (!capacity.tryAcquire()) {
			return busy(QualityCoverage.empty(), started);
		}
		boolean handedToWorker = false;
		try {
			WorkspaceInspection inspection;
			try {
				inspection = inspector.inspect(workspace);
			}
			catch (WorkspaceRejectedException ex) {
				return result(QualityScanOutcome.FAILED, List.of(), QualityCoverage.empty(), started,
						QUALITY_WORKSPACE_INVALID);
			}
			QualityCoverage found = new QualityCoverage(inspection.javaFilesFound(), 0, inspection.skipped(), 0, 0,
					false);
			if (inspection.javaFilesFound() == 0) {
				return result(
						inspection.walkTruncated() ? QualityScanOutcome.PARTIAL : QualityScanOutcome.UNSUPPORTED,
						List.of(), found, started, QUALITY_NO_JAVA_SOURCE);
			}
			if (inspection.files().isEmpty()) {
				return result(QualityScanOutcome.FAILED, List.of(), found, started, QUALITY_LIMITS_EXCEEDED);
			}

			ScanJob job = new ScanJob(inspection.files());
			pending.incrementAndGet();
			try {
				executor.execute(job);
			}
			catch (RejectedExecutionException ex) {
				pending.decrementAndGet();
				return busy(found, started);
			}
			// From here on the job owns the permit: it is returned when the task exits, when a queued
			// task is removed, or when the queue is drained at shutdown.
			handedToWorker = true;

			Outcome outcome;
			try {
				outcome = job.ticket.outcome.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
			}
			catch (TimeoutException ex) {
				outcome = abandon(job);
				if (outcome == null) {
					log.warn("PMD scan timed out; its worker keeps its capacity slot until the thread exits");
					return result(QualityScanOutcome.FAILED, List.of(), found, started, QUALITY_TIMEOUT);
				}
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
				outcome = abandon(job);
				if (outcome == null) {
					return result(QualityScanOutcome.FAILED, List.of(), found, started, QUALITY_INTERRUPTED);
				}
			}
			catch (ExecutionException ex) {
				return result(QualityScanOutcome.FAILED, List.of(), found, started, QUALITY_TOOL_ERROR);
			}

			if (outcome.cancelled()) {
				return busy(found, started);
			}
			if (outcome.error() != null) {
				// Tool messages can contain source text, so only the exception type is logged.
				log.warn("PMD analysis failed: {}", outcome.error().getClass().getSimpleName());
				return result(QualityScanOutcome.FAILED, List.of(), found, started, QUALITY_TOOL_ERROR);
			}
			return normalize(inspection, outcome.report(), started);
		}
		finally {
			if (!handedToWorker) {
				capacity.release();
			}
		}
	}

	/**
	 * Gives up on a scan whose caller stopped waiting. Returns {@code null} when the scan is abandoned, or
	 * the already published outcome when the worker finished first. A queued job is removed so it frees
	 * its queue slot; a running job is only asked to stop and keeps its slot until it exits.
	 */
	private Outcome abandon(ScanJob job) {
		if (!job.ticket.abandon()) {
			return job.ticket.outcome.getNow(null);
		}
		if (executor.remove(job)) {
			pending.decrementAndGet();
			capacity.release();
		}
		return null;
	}

	private QualityScanResult busy(QualityCoverage found, Instant started) {
		return result(QualityScanOutcome.FAILED, List.of(), found, started, QUALITY_BUSY);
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
		int majorFindings = (int) all.stream().filter(finding -> finding.priority() <= 2).count();
		boolean truncated = all.size() > properties.maxFindings();
		List<QualityFinding> findings = truncated ? all.subList(0, properties.maxFindings()) : all;

		Set<String> failedFiles = new HashSet<>();
		for (RawProcessingError error : raw.processingErrors()) {
			failedFiles.add(error.absolutePath());
		}
		int analyzed = Math.max(0, inspection.files().size() - failedFiles.size());
		QualityCoverage coverage = new QualityCoverage(inspection.javaFilesFound(), analyzed, inspection.skipped(),
				failedFiles.size(), all.size(), majorFindings, truncated);

		boolean partial = !failedFiles.isEmpty() || inspection.skipped() > 0 || inspection.walkTruncated()
				|| dropped > 0;
		return result(partial ? QualityScanOutcome.PARTIAL : QualityScanOutcome.SUCCESS, findings, coverage, started,
				partial ? QUALITY_PARTIAL_COVERAGE : null);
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

	private QualityScanResult result(QualityScanOutcome outcome, List<QualityFinding> findings,
			QualityCoverage coverage, Instant started, String failureCode) {
		return new QualityScanResult(outcome, findings, coverage,
				new QualityToolInfo("PMD", runner.version(), RULESET), started, clock.instant(), failureCode);
	}

	/** Prefix of this provider's worker thread names, so tests can count its threads. */
	String threadPrefix() {
		return threadPrefix;
	}

	/** Workers running PMD now, including runs whose caller already timed out. Never above maxActive. */
	int activeWorkers() {
		return active.get();
	}

	/** Scans waiting for a worker. Never above maxPending. */
	int pendingScans() {
		return pending.get();
	}

	/** Results that arrived after their scan was abandoned and were dropped. */
	int discardedResults() {
		return discarded.get();
	}

	/**
	 * Stops accepting scans, answers queued scans with BUSY and asks running workers to stop. Running
	 * workers cannot be forced to stop, so one that ignores the request is logged and left to finish;
	 * its thread is a daemon and does not keep the JVM alive.
	 */
	@PreDestroy
	void shutdown() {
		List<Runnable> drained = executor.shutdownNow();
		for (Runnable task : drained) {
			if (task instanceof ScanJob job && job.ticket.cancelQueued()) {
				pending.decrementAndGet();
				capacity.release();
			}
		}
		try {
			if (!executor.awaitTermination(SHUTDOWN_GRACE.toMillis(), TimeUnit.MILLISECONDS)) {
				log.warn("PMD worker threads are still running after shutdown; they cannot be force-stopped");
			}
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
	}

	private record Outcome(RawPmdReport report, Throwable error, boolean cancelled) {
	}

	/** Decides once whether a scan's result is delivered, and lets a timeout interrupt its worker. */
	private static final class ScanTicket {

		private enum State { QUEUED, RUNNING, FINISHED, ABANDONED }

		private final AtomicReference<State> state = new AtomicReference<>(State.QUEUED);

		private final CompletableFuture<Outcome> outcome = new CompletableFuture<>();

		private Thread worker;

		synchronized boolean start(Thread thread) {
			if (state.compareAndSet(State.QUEUED, State.RUNNING)) {
				worker = thread;
				return true;
			}
			return false;
		}

		/** Delivers the result unless the scan was abandoned in the meantime. */
		boolean publish(Outcome result) {
			if (state.compareAndSet(State.RUNNING, State.FINISHED)) {
				outcome.complete(result);
				return true;
			}
			return false;
		}

		/** Returns false only if the scan already finished; interrupting the worker is best effort. */
		synchronized boolean abandon() {
			for (;;) {
				State current = state.get();
				if (current == State.FINISHED) {
					return false;
				}
				if (current == State.ABANDONED) {
					return true;
				}
				if (state.compareAndSet(current, State.ABANDONED)) {
					if (worker != null) {
						worker.interrupt();
					}
					return true;
				}
			}
		}

		boolean cancelQueued() {
			if (state.compareAndSet(State.QUEUED, State.ABANDONED)) {
				outcome.complete(new Outcome(null, null, true));
				return true;
			}
			return false;
		}

		synchronized void release() {
			worker = null;
		}
	}

	private final class ScanJob implements Runnable {

		private final ScanTicket ticket = new ScanTicket();

		private final List<Path> files;

		ScanJob(List<Path> files) {
			this.files = files;
		}

		@Override
		public void run() {
			pending.decrementAndGet();
			try {
				if (!ticket.start(Thread.currentThread())) {
					return;
				}
				active.incrementAndGet();
				try {
					publish(new Outcome(runner.run(files), null, false));
				}
				catch (Throwable ex) {
					publish(new Outcome(null, ex, false));
					if (ex instanceof Error error) {
						throw error;
					}
				}
				finally {
					active.decrementAndGet();
				}
			}
			finally {
				ticket.release();
				capacity.release();
			}
		}

		private void publish(Outcome outcome) {
			if (!ticket.publish(outcome)) {
				if (outcome.report() != null) {
					discarded.incrementAndGet();
				}
				log.debug("PMD outcome discarded because its scan was abandoned");
			}
		}
	}

	private static final class WorkerThreads implements ThreadFactory {

		private final AtomicInteger counter = new AtomicInteger();

		private final String prefix;

		WorkerThreads(String prefix) {
			this.prefix = prefix;
		}

		@Override
		public Thread newThread(Runnable task) {
			Thread thread = new Thread(task, prefix + counter.incrementAndGet());
			thread.setDaemon(true);
			return thread;
		}
	}
}
