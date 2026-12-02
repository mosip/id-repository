package io.mosip.idrepository.pipeline;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.After;
import org.junit.Test;

public class PendingVidNotifyTest {

	@After
	public void tearDown() {
		PendingVidNotify.clear();
		PendingCredentialSync.clear();
	}

	@Test
	public void enqueuePollRunsOnce() {
		AtomicBoolean ran = new AtomicBoolean(false);
		PendingVidNotify.enqueue(() -> ran.set(true));
		Runnable task = PendingVidNotify.poll();
		assertTrue(task != null);
		task.run();
		assertTrue(ran.get());
		assertNull(PendingVidNotify.poll());
	}

	@Test
	public void hasPendingCredentialSyncGatesDeferral() {
		assertFalse(PendingCredentialSync.hasPending());
		PendingCredentialSync.enqueue("u", "e", "ACTIVATED", null, false, "r1");
		assertTrue(PendingCredentialSync.hasPending());
		PendingCredentialSync.poll();
		assertFalse(PendingCredentialSync.hasPending());
	}
}
