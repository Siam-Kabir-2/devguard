package com.devguard.qualityscan;

import static org.assertj.core.api.Assertions.assertThat;

import com.devguard.qualityscan.PmdRunner.RawPmdReport;
import com.devguard.qualityscan.PmdRunner.RawViolation;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Regression tests for the PMD worker lifecycle. A fake runner that can be held, interrupted and
 * released with latches stands in for PMD, so the tests need no real PMD and no sleeps for ordering.
 * The only waits are "until this condition holds" loops with a generous upper bound.
 */
class PmdWorkerLifecycleTest {

	private static final Instant NOW = Instant.parse("2026-12-05T10:00:00Z");

	private static final Duration SHORT = Duration.ofMillis(150);

	private static final Duration LONG = Duration.ofSeconds(60);

	@TempDir
	Path sandbox;

	Path workspace;

	ExecutorService callers;

	PmdCodeQualityProvider provider;

	@BeforeEach
	void setUp() throws IOException {
		workspace = Files.createDirectories(sandbox.resolve("ws"));
		Files.writeString(workspace.resolve("A.java"), "class A {}");
		callers = Executors.newCachedThreadPool();
	}

	@AfterEach
	void tearDown() {
		if (provider != null) {
			provider.shutdown();
		}
		callers.shutdownNow();
	}

	/** Fake PMD: blocks until released, records interruption, and can ignore it like a stuck run. */
	private final class ControllableRunner implements PmdRunner {

		final AtomicInteger starts = new AtomicInteger();

		final CountDownLatch started;

		final CountDownLatch interrupted = new CountDownLatch(1);

		final CountDownLatch release = new CountDownLatch(1);

		final CountDownLatch exited;

		final boolean ignoreInterruption;

		ControllableRunner(int expectedStarts, boolean ignoreInterruption) {
			this.started = new CountDownLatch(expectedStarts);
			this.exited = new CountDownLatch(expectedStarts);
			this.ignoreInterruption = ignoreInterruption;
		}

		@Override
		public RawPmdReport run(List<Path> files) throws Exception {
			starts.incrementAndGet();
			started.countDown();
			try {
				while (true) {
					try {
						release.await();
						break;
					}
					catch (InterruptedException ex) {
						interrupted.countDown();
						if (!ignoreInterruption) {
							throw ex;
						}
					}
				}
				return new RawPmdReport(
						List.of(new RawViolation(workspace.toRealPath().resolve("A.java").toString(), "SomeRule", 3, 1,
								"late finding")),
						List.of());
			}
			finally {
				exited.countDown();
			}
		}
	}

	private PmdCodeQualityProvider provider(PmdRunner runner, int maxActive, int maxPending,
			ConcurrentLinkedQueue<Duration> timeouts) {
		QualityProperties properties = new QualityProperties(sandbox, 100, 10_000, 1_000_000, 10, LONG, 100);
		provider = new PmdCodeQualityProvider(new WorkspaceInspector(properties), runner, properties,
				new QualityWorkerLimits(maxActive, maxPending), () -> {
					Duration next = timeouts.poll();
					return next != null ? next : LONG;
				}, Clock.fixed(NOW, ZoneOffset.UTC));
		return provider;
	}

	private ConcurrentLinkedQueue<Duration> timeouts(Duration... values) {
		return new ConcurrentLinkedQueue<>(List.of(values));
	}

	private Future<QualityScanResult> scanInBackground() {
		Callable<QualityScanResult> call = () -> provider.analyze(workspace);
		return callers.submit(call);
	}

	private static void await(CountDownLatch latch, String what) throws InterruptedException {
		assertThat(latch.await(10, TimeUnit.SECONDS)).as("timed out waiting for: " + what).isTrue();
	}

	private static void awaitCondition(BooleanSupplier condition, String what) throws InterruptedException {
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
		while (!condition.getAsBoolean()) {
			assertThat(System.nanoTime()).as("timed out waiting for: " + what).isLessThan(deadline);
			Thread.sleep(2);
		}
	}

	/** Live worker threads of this test's provider only; other tests' pools have their own prefix. */
	private long pmdThreads() {
		return Thread.getAllStackTraces().keySet().stream()
			.filter(thread -> thread.getName().startsWith(provider.threadPrefix()) && thread.isAlive())
			.count();
	}

	@Test
	void timedOutWorkerKeepsItsCapacityUntilItReallyExitsAndItsLateResultIsDropped() throws Exception {
		ControllableRunner runner = new ControllableRunner(1, true);
		provider(runner, 1, 1, timeouts(SHORT));

		// 1. Start a scan and wait until the fake runner is really running.
		Future<QualityScanResult> first = scanInBackground();
		await(runner.started, "first run to start");

		// 2. It times out. The caller gets the timeout, and the runner saw the interruption but stays active.
		QualityScanResult timedOut = first.get(10, TimeUnit.SECONDS);
		assertThat(timedOut.outcome()).isEqualTo(QualityScanOutcome.FAILED);
		assertThat(timedOut.failureCode()).isEqualTo(PmdCodeQualityProvider.QUALITY_TIMEOUT);
		assertThat(timedOut.findings()).isEmpty();
		await(runner.interrupted, "runner to observe the interruption");
		assertThat(runner.exited.getCount()).isEqualTo(1);
		assertThat(provider.activeWorkers()).isEqualTo(1);

		// 3. One more scan may wait in the single pending slot (long timeout, so it stays queued).
		Future<QualityScanResult> queued = scanInBackground();
		awaitCondition(() -> provider.pendingScans() == 1, "second scan to be queued");

		// 4. Everything else is rejected at once; no extra worker or thread appears.
		for (int i = 0; i < 25; i++) {
			QualityScanResult busy = provider.analyze(workspace);
			assertThat(busy.outcome()).isEqualTo(QualityScanOutcome.FAILED);
			assertThat(busy.failureCode()).isEqualTo(PmdCodeQualityProvider.QUALITY_BUSY);
			assertThat(provider.activeWorkers()).isLessThanOrEqualTo(1);
			assertThat(provider.pendingScans()).isLessThanOrEqualTo(1);
			assertThat(runner.starts.get()).isEqualTo(1);
			assertThat(pmdThreads()).isLessThanOrEqualTo(1);
		}

		// 5. The stuck worker finally exits: its late "success" must not be published for the timed-out scan.
		runner.release.countDown();
		await(runner.exited, "first run to exit");
		awaitCondition(() -> provider.discardedResults() == 1, "late result to be discarded");
		assertThat(timedOut.findings()).isEmpty();
		assertThat(timedOut.failureCode()).isEqualTo(PmdCodeQualityProvider.QUALITY_TIMEOUT);

		// 6. Capacity is recovered: the queued scan now runs and succeeds with its own result.
		QualityScanResult second = queued.get(10, TimeUnit.SECONDS);
		assertThat(second.outcome()).isEqualTo(QualityScanOutcome.SUCCESS);
		assertThat(second.findings()).hasSize(1);
		awaitCondition(() -> provider.activeWorkers() == 0 && provider.pendingScans() == 0, "workers to go idle");

		// 7. A new scan can run, and only one worker thread ever existed.
		QualityScanResult third = provider.analyze(workspace);
		assertThat(third.outcome()).isEqualTo(QualityScanOutcome.SUCCESS);
		assertThat(runner.starts.get()).isEqualTo(3);
		assertThat(pmdThreads()).isLessThanOrEqualTo(1);
		assertThat(provider.discardedResults()).isEqualTo(1);
	}

	@Test
	void repeatedTimeoutsNeverAccumulateWorkers() throws Exception {
		ControllableRunner runner = new ControllableRunner(1, true);
		provider(runner, 1, 0, timeouts(SHORT));

		Future<QualityScanResult> first = scanInBackground();
		await(runner.started, "first run to start");
		assertThat(first.get(10, TimeUnit.SECONDS).failureCode()).isEqualTo(PmdCodeQualityProvider.QUALITY_TIMEOUT);

		for (int i = 0; i < 40; i++) {
			assertThat(provider.analyze(workspace).failureCode()).isEqualTo(PmdCodeQualityProvider.QUALITY_BUSY);
		}

		assertThat(runner.starts.get()).isEqualTo(1);
		assertThat(provider.activeWorkers()).isEqualTo(1);
		assertThat(pmdThreads()).isEqualTo(1);

		runner.release.countDown();
		await(runner.exited, "worker to exit");
		awaitCondition(() -> provider.activeWorkers() == 0, "worker to go idle");
		assertThat(provider.analyze(workspace).outcome()).isEqualTo(QualityScanOutcome.SUCCESS);
	}

	@Test
	void configuredActiveLimitIsRespectedAndNeverExceeded() throws Exception {
		ControllableRunner runner = new ControllableRunner(2, true);
		provider(runner, 2, 0, timeouts());

		Future<QualityScanResult> a = scanInBackground();
		Future<QualityScanResult> b = scanInBackground();
		await(runner.started, "both workers to start");

		assertThat(provider.activeWorkers()).isEqualTo(2);
		for (int i = 0; i < 10; i++) {
			assertThat(provider.analyze(workspace).failureCode()).isEqualTo(PmdCodeQualityProvider.QUALITY_BUSY);
			assertThat(provider.activeWorkers()).isLessThanOrEqualTo(2);
		}
		assertThat(runner.starts.get()).isEqualTo(2);

		runner.release.countDown();
		assertThat(a.get(10, TimeUnit.SECONDS).outcome()).isEqualTo(QualityScanOutcome.SUCCESS);
		assertThat(b.get(10, TimeUnit.SECONDS).outcome()).isEqualTo(QualityScanOutcome.SUCCESS);
	}

	@Test
	void queuedScanThatTimesOutLeavesTheQueueAndNeverRuns() throws Exception {
		ControllableRunner runner = new ControllableRunner(1, true);
		provider(runner, 1, 1, timeouts(LONG, SHORT));

		Future<QualityScanResult> running = scanInBackground();
		await(runner.started, "worker to start");

		QualityScanResult queuedTimeout = provider.analyze(workspace);

		assertThat(queuedTimeout.failureCode()).isEqualTo(PmdCodeQualityProvider.QUALITY_TIMEOUT);
		assertThat(provider.pendingScans()).isZero();
		assertThat(runner.starts.get()).isEqualTo(1);

		// The freed queue slot can be used again.
		Future<QualityScanResult> another = scanInBackground();
		awaitCondition(() -> provider.pendingScans() == 1, "queue slot to be reusable");

		runner.release.countDown();
		assertThat(running.get(10, TimeUnit.SECONDS).outcome()).isEqualTo(QualityScanOutcome.SUCCESS);
		assertThat(another.get(10, TimeUnit.SECONDS).outcome()).isEqualTo(QualityScanOutcome.SUCCESS);
	}

	@Test
	void normalScanSucceedsAndLeavesNoActiveOrPendingWork() throws Exception {
		ControllableRunner runner = new ControllableRunner(1, false);
		provider(runner, 1, 1, timeouts());
		runner.release.countDown();

		QualityScanResult result = provider.analyze(workspace);

		assertThat(result.outcome()).isEqualTo(QualityScanOutcome.SUCCESS);
		assertThat(result.findings()).hasSize(1);
		awaitCondition(() -> provider.activeWorkers() == 0 && provider.pendingScans() == 0, "idle");
		assertThat(provider.discardedResults()).isZero();
	}

	@Test
	void cooperativeWorkerStopsOnTimeoutAndCapacityIsRecovered() throws Exception {
		ControllableRunner runner = new ControllableRunner(1, false);
		provider(runner, 1, 0, timeouts(SHORT));

		Future<QualityScanResult> first = scanInBackground();
		await(runner.started, "worker to start");
		assertThat(first.get(10, TimeUnit.SECONDS).failureCode()).isEqualTo(PmdCodeQualityProvider.QUALITY_TIMEOUT);

		await(runner.interrupted, "interruption");
		await(runner.exited, "worker to exit after interruption");
		awaitCondition(() -> provider.activeWorkers() == 0, "capacity to be released");

		runner.release.countDown();
		assertThat(provider.analyze(workspace).outcome()).isEqualTo(QualityScanOutcome.SUCCESS);
		assertThat(provider.discardedResults()).isZero();
	}

	@Test
	void shutdownAnswersQueuedScansWithBusyAsksWorkersToStopAndRefusesNewScans() throws Exception {
		ControllableRunner runner = new ControllableRunner(1, true);
		provider(runner, 1, 1, timeouts(SHORT, LONG));

		Future<QualityScanResult> running = scanInBackground();
		await(runner.started, "worker to start");
		running.get(10, TimeUnit.SECONDS);
		Future<QualityScanResult> queued = scanInBackground();
		awaitCondition(() -> provider.pendingScans() == 1, "scan to be queued");

		provider.shutdown();

		assertThat(queued.get(10, TimeUnit.SECONDS).failureCode()).isEqualTo(PmdCodeQualityProvider.QUALITY_BUSY);
		await(runner.interrupted, "worker to be asked to stop");
		assertThat(provider.pendingScans()).isZero();
		assertThat(provider.analyze(workspace).failureCode()).isEqualTo(PmdCodeQualityProvider.QUALITY_BUSY);

		runner.release.countDown();
		await(runner.exited, "worker to exit");
		awaitCondition(() -> provider.activeWorkers() == 0, "worker cleanup");
	}

	@Test
	void unexpectedToolErrorsStayVisibleAndFreeTheWorker() throws Exception {
		PmdRunner failing = files -> {
			throw new IllegalStateException("tool exploded");
		};
		provider(failing, 1, 0, timeouts());

		QualityScanResult result = provider.analyze(workspace);

		assertThat(result.failureCode()).isEqualTo(PmdCodeQualityProvider.QUALITY_TOOL_ERROR);
		assertThat(result.outcome()).isEqualTo(QualityScanOutcome.FAILED);
		awaitCondition(() -> provider.activeWorkers() == 0, "worker to be released");
		assertThat(provider.analyze(workspace).failureCode()).isEqualTo(PmdCodeQualityProvider.QUALITY_TOOL_ERROR);
	}
}
