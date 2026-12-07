package io.mosip.idrepository.identity.service.impl;

import java.util.concurrent.TimeUnit;

import io.mosip.idrepository.core.security.IdRepoSecurityManager;
import io.mosip.kernel.core.logger.spi.Logger;

/**
 * Shared timing helper for identity {@code service.impl} public operations.
 * <p>
 * Logs wall-clock {@code durationMs} at INFO after each timed call for performance analysis.
 * </p>
 */
final class IdentityServicePerformanceLog {

	private IdentityServicePerformanceLog() {
	}

	/**
	 * Logs elapsed time since {@code startNanos}.
	 *
	 * @param logger     MOSIP logger
	 * @param className  service id / class name
	 * @param method     operation name
	 * @param startNanos {@link System#nanoTime()} captured at start
	 */
	static void log(Logger logger, String className, String method, long startNanos) {
		long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
		logger.info(IdRepoSecurityManager.getUser(), className, method,
				"Time taken for " + method + ": " + durationMs + " ms");
	}

	/**
	 * Per-step wall-clock timer for one operation; each {@link #step} records the time since the
	 * previous step (or since creation).
	 */
	static final class Steps {

		private final long startNanos = System.nanoTime();

		private long lastNanos = startNanos;

		private final StringBuilder steps = new StringBuilder();

		/**
		 * @param name step name, logged as {@code <name>Ms=<elapsed>}
		 */
		void step(String name) {
			long now = System.nanoTime();
			steps.append(' ').append(name).append("Ms=").append(TimeUnit.NANOSECONDS.toMillis(now - lastNanos));
			lastNanos = now;
		}

		/**
		 * Logs {@code <label> <detail> outcome=<OK|FAILED> <steps> totalMs=<elapsed>} at INFO.
		 *
		 * @param logger    MOSIP logger
		 * @param className service id / class name
		 * @param method    operation name
		 * @param label     fixed prefix to grep for
		 * @param detail    request identifiers, e.g. {@code regId=...}
		 * @param ok        whether the operation completed without an exception
		 */
		void log(Logger logger, String className, String method, String label, String detail, boolean ok) {
			long totalMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
			logger.info(IdRepoSecurityManager.getUser(), className, method, label + " " + detail + " outcome="
					+ (ok ? "OK" : "FAILED") + steps + " totalMs=" + totalMs);
		}
	}
}
