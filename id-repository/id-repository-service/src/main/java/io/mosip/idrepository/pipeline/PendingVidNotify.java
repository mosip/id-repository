package io.mosip.idrepository.pipeline;

/**
 * Defers VID credential / IDA notification until after the identity transaction ends.
 * <p>
 * During {@code draft/publish}, {@code activateDraftVid} commits on the VID transaction
 * manager while the identity TX is still open. Scheduling {@code notifyVIDCredential} on
 * VID {@code afterCommit} therefore races the uncommitted UIN row (I3 → IDC-007).
 * </p>
 * <p>
 * When {@link PendingCredentialSync} already has a task on this thread, VID notify is
 * enqueued here and drained from
 * {@link io.mosip.idrepository.manager.CredentialStatusManager#runPendingAfterIdentityCommit()}.
 * </p>
 */
public final class PendingVidNotify {

	private static final ThreadLocal<Runnable> PENDING = new ThreadLocal<>();

	private PendingVidNotify() {
	}

	/** Replace any pending VID notify runnable for this thread. */
	public static void enqueue(Runnable notifyTask) {
		if (notifyTask != null) {
			PENDING.set(notifyTask);
		}
	}

	/** @return pending notify runnable, or {@code null} */
	public static Runnable poll() {
		Runnable task = PENDING.get();
		PENDING.remove();
		return task;
	}

	/** Drop without running. */
	public static void clear() {
		PENDING.remove();
	}
}
