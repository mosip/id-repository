package io.mosip.idrepository.manager;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.Test;

/**
 * Regression for shared-pool deadlock: credential orchestration waiting on biometric
 * extraction scheduled on the same bounded executor never runs the extraction task.
 * Separate pools (credentialAfterCommitExecutor vs withSecurityContext) avoid that.
 */
public class CredentialAfterCommitExecutorIsolationTest {

	@Test
	public void separatePoolsAllowExtractionWhileIssuanceWaits() throws Exception {
		ExecutorService issuancePool = Executors.newFixedThreadPool(1);
		ExecutorService extractionPool = Executors.newFixedThreadPool(1);
		try {
			CountDownLatch extractionStarted = new CountDownLatch(1);
			CountDownLatch releaseExtraction = new CountDownLatch(1);
			AtomicBoolean extractionDone = new AtomicBoolean(false);

			Future<?> extraction = extractionPool.submit(() -> {
				extractionStarted.countDown();
				await(releaseExtraction);
				extractionDone.set(true);
				return null;
			});

			Future<?> issuance = issuancePool.submit(() -> {
				assertTrue("extraction must start while issuance worker is busy waiting",
						extractionStarted.await(2, TimeUnit.SECONDS));
				releaseExtraction.countDown();
				extraction.get(2, TimeUnit.SECONDS);
				return null;
			});

			issuance.get(5, TimeUnit.SECONDS);
			assertTrue(extractionDone.get());
		} finally {
			issuancePool.shutdownNow();
			extractionPool.shutdownNow();
		}
	}

	@Test
	public void sharedPoolDeadlocksWhenIssuanceWaitsOnQueuedExtraction() throws Exception {
		ExecutorService shared = Executors.newFixedThreadPool(1);
		try {
			CountDownLatch issuanceHoldsWorker = new CountDownLatch(1);
			AtomicBoolean extractionRanWhileBlocked = new AtomicBoolean(false);

			Future<?> issuance = shared.submit(() -> {
				issuanceHoldsWorker.countDown();
				// Schedule extraction on the same pool after this worker is occupied — mirrors
				// @Async("withSecurityContext") from an issuance task on that pool.
				Future<?> extraction = shared.submit(() -> extractionRanWhileBlocked.set(true));
				try {
					extraction.get(300, TimeUnit.MILLISECONDS);
					fail("shared pool should not complete nested extraction while worker is blocked");
				} catch (Exception expected) {
					// timeout — expected deadlock symptom
				}
				assertTrue("extraction must not have run while the only shared worker was blocked",
						!extractionRanWhileBlocked.get());
				extraction.cancel(true);
				return null;
			});

			assertTrue(issuanceHoldsWorker.await(2, TimeUnit.SECONDS));
			issuance.get(2, TimeUnit.SECONDS);
		} finally {
			shared.shutdownNow();
		}
	}

	private static void await(CountDownLatch latch) {
		try {
			if (!latch.await(5, TimeUnit.SECONDS)) {
				fail("latch timed out");
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			fail("interrupted");
		}
	}
}
