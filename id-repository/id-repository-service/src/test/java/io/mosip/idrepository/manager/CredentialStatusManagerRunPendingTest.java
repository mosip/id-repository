package io.mosip.idrepository.manager;

import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.Spy;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.test.util.ReflectionTestUtils;

import io.mosip.idrepository.pipeline.PendingCredentialSync;

@RunWith(MockitoJUnitRunner.class)
public class CredentialStatusManagerRunPendingTest {

	@Spy
	@InjectMocks
	private CredentialStatusManager credentialStatusManager;

	@Mock
	private Executor credentialAfterCommitExecutor;

	@Before
	public void setUp() {
		PendingCredentialSync.clear();
		ReflectionTestUtils.setField(credentialStatusManager, "credentialAfterCommitExecutor",
				credentialAfterCommitExecutor);
		Mockito.doNothing().when(credentialStatusManager).processSynchronouslyAfterIssueCredential(anyString(),
				anyString(), anyString(), isNull(), anyBoolean(), anyString());
	}

	@After
	public void tearDown() {
		PendingCredentialSync.clear();
	}

	@Test
	public void runPendingSubmitsToDedicatedExecutor() {
		PendingCredentialSync.enqueue("uin", "enc", "ACTIVATED", null, false, "req-1");
		credentialStatusManager.runPendingAfterIdentityCommit();
		verify(credentialAfterCommitExecutor, times(1)).execute(any(Runnable.class));
		verify(credentialStatusManager, never()).processSynchronouslyAfterIssueCredential(anyString(), anyString(),
				anyString(), isNull(), anyBoolean(), anyString());
		assertNull(PendingCredentialSync.poll());
	}

	@Test
	public void rejectedSubmissionRunsSyncAndDoesNotRethrow() {
		PendingCredentialSync.enqueue("uin", "enc", "ACTIVATED", null, false, "req-reject");
		doThrow(new RejectedExecutionException("queue full")).when(credentialAfterCommitExecutor)
				.execute(any(Runnable.class));

		credentialStatusManager.runPendingAfterIdentityCommit();

		verify(credentialStatusManager, times(1)).processSynchronouslyAfterIssueCredential("uin", "enc", "ACTIVATED",
				null, false, "req-reject");
		assertNull(PendingCredentialSync.poll());
	}

	@Test
	public void missingExecutorRunsSync() {
		ReflectionTestUtils.setField(credentialStatusManager, "credentialAfterCommitExecutor", null);
		PendingCredentialSync.enqueue("uin", "enc", "ACTIVATED", null, true, "req-sync");

		credentialStatusManager.runPendingAfterIdentityCommit();

		verify(credentialStatusManager, times(1)).processSynchronouslyAfterIssueCredential("uin", "enc", "ACTIVATED",
				null, true, "req-sync");
	}

	@Test
	public void restorePutsTaskBackOnThreadLocal() {
		PendingCredentialSync.Task task = new PendingCredentialSync.Task("u", "e", "ACTIVATED", null, false, "r");
		PendingCredentialSync.restore(task);
		PendingCredentialSync.Task polled = PendingCredentialSync.poll();
		org.junit.Assert.assertEquals("r", polled.getRequestId());
		assertNull(PendingCredentialSync.poll());
	}

	@Test
	public void noPendingIsNoOp() {
		AtomicInteger runs = new AtomicInteger();
		ReflectionTestUtils.setField(credentialStatusManager, "credentialAfterCommitExecutor",
				(Executor) r -> runs.incrementAndGet());
		credentialStatusManager.runPendingAfterIdentityCommit();
		org.junit.Assert.assertEquals(0, runs.get());
	}
}
