package io.mosip.idrepository.config;

import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.ForkJoinPool;

import org.springframework.security.concurrent.DelegatingSecurityContextRunnable;

/**
 * Executor for blocking remote I/O fanned out from a request or credential worker: object-store
 * reads and writes, datashare upload, keymanager sign and encrypt.
 * <p>
 * Replaces the JVM common {@link ForkJoinPool}, whose parallelism is sized for CPU work and is
 * pinned low in the container. The caller's security context is carried to the worker thread.
 * A task submitted from a thread that is already running an I/O task runs inline, so a nested
 * fan-out never waits on the same bounded pool it occupies.
 * </p>
 */
public final class IdRepoIoExecutor implements Executor {

	private static final ThreadLocal<Boolean> RUNNING_IO_TASK = ThreadLocal.withInitial(() -> Boolean.FALSE);

	private final Executor pool;

	/**
	 * @param pool bounded pool that runs the tasks; it should run rejected tasks on the caller
	 */
	public IdRepoIoExecutor(Executor pool) {
		this.pool = Objects.requireNonNull(pool, "pool");
	}

	@Override
	public void execute(Runnable task) {
		if (RUNNING_IO_TASK.get()) {
			task.run();
			return;
		}
		Runnable withContext = new DelegatingSecurityContextRunnable(task);
		pool.execute(() -> {
			RUNNING_IO_TASK.set(Boolean.TRUE);
			try {
				withContext.run();
			} finally {
				RUNNING_IO_TASK.remove();
			}
		});
	}

	/**
	 * @param ioExecutor the injected I/O executor; {@code null} when the bean is absent (unit tests)
	 * @return {@code ioExecutor}, or the common pool when it is {@code null}
	 */
	public static Executor orCommonPool(Executor ioExecutor) {
		return ioExecutor != null ? ioExecutor : ForkJoinPool.commonPool();
	}
}
