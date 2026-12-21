package io.mosip.idrepository.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

public class IdRepoIoExecutorTest {

	private ThreadPoolTaskExecutor pool;

	private IdRepoIoExecutor executor;

	@Before
	public void setUp() {
		pool = new ThreadPoolTaskExecutor();
		pool.setCorePoolSize(1);
		pool.setMaxPoolSize(1);
		pool.setQueueCapacity(1);
		pool.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
		pool.setThreadNamePrefix("io-test-");
		pool.initialize();
		executor = new IdRepoIoExecutor(pool);
	}

	@After
	public void tearDown() {
		pool.shutdown();
		SecurityContextHolder.clearContext();
	}

	@Test
	public void nestedFanOutOnSingleThreadPoolCompletes() throws Exception {
		CompletableFuture<Integer> outer = CompletableFuture.supplyAsync(() -> {
			CompletableFuture<Integer> a = CompletableFuture.supplyAsync(() -> 1, executor);
			CompletableFuture<Integer> b = CompletableFuture.supplyAsync(() -> 2, executor);
			return a.join() + b.join();
		}, executor);

		assertEquals(Integer.valueOf(3), outer.get(5, TimeUnit.SECONDS));
	}

	@Test
	public void callerSecurityContextReachesWorker() throws Exception {
		Authentication auth = new TestingAuthenticationToken("regproc", "n/a");
		SecurityContextHolder.getContext().setAuthentication(auth);

		Authentication seen = CompletableFuture
				.supplyAsync(() -> SecurityContextHolder.getContext().getAuthentication(), executor)
				.get(5, TimeUnit.SECONDS);

		assertSame(auth, seen);
	}

	@Test
	public void fullQueueRunsOnCaller() throws Exception {
		CountDownLatch release = new CountDownLatch(1);
		executor.execute(() -> awaitQuietly(release));
		executor.execute(() -> { });

		AtomicReference<Thread> ranOn = new AtomicReference<>();
		executor.execute(() -> ranOn.set(Thread.currentThread()));
		release.countDown();

		assertSame(Thread.currentThread(), ranOn.get());
	}

	@Test
	public void workerRunsOffCallerThread() throws Exception {
		Thread worker = CompletableFuture.supplyAsync(Thread::currentThread, executor).get(5, TimeUnit.SECONDS);

		assertNotEquals(Thread.currentThread(), worker);
	}

	@Test
	public void missingBeanFallsBackToCommonPool() {
		assertSame(ForkJoinPool.commonPool(), IdRepoIoExecutor.orCommonPool(null));
		assertSame(executor, IdRepoIoExecutor.orCommonPool(executor));
	}

	private static void awaitQuietly(CountDownLatch latch) {
		try {
			latch.await(5, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
