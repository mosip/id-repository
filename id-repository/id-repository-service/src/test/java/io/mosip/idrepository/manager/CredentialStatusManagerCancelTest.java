package io.mosip.idrepository.manager;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Guards against cancel-before-reissue publishing INVALID for the same requestId
 * that is about to be issued (CREATE / convention-based RID reuse).
 */
@RunWith(MockitoJUnitRunner.class)
public class CredentialStatusManagerCancelTest {

	@InjectMocks
	private CredentialStatusManager credentialStatusManager;

	@Mock
	private CredentialServiceManager credManager;

	@Before
	public void before() {
		ReflectionTestUtils.setField(credentialStatusManager, "credentailStatusUpdateTopic", "CREDENTIAL_STATUS_UPDATE");
	}

	@Test
	public void createDoesNotCancel() {
		ReflectionTestUtils.invokeMethod(credentialStatusManager, "maybeCancelPriorIssuedRequest", false, "RID-1",
				"RID-1");
		verify(credManager, never()).updateEventProcessingStatus(anyString(), anyString(), anyString());
	}

	@Test
	public void updateSkipsCancelWhenSameRequestId() {
		ReflectionTestUtils.invokeMethod(credentialStatusManager, "maybeCancelPriorIssuedRequest", true, "RID-1",
				"RID-1");
		verify(credManager, never()).updateEventProcessingStatus(anyString(), anyString(), anyString());
	}

	@Test
	public void updateCancelsDifferentPriorRequestId() {
		ReflectionTestUtils.invokeMethod(credentialStatusManager, "maybeCancelPriorIssuedRequest", true, "OLD-UUID",
				"NEW-UUID");
		verify(credManager, times(1)).updateEventProcessingStatus(eq("OLD-UUID"), eq("INVALID"),
				eq("CREDENTIAL_STATUS_UPDATE"));
	}

	@Test
	public void updateWithNullIssueIdCancelsPipelineRequestId() {
		ReflectionTestUtils.invokeMethod(credentialStatusManager, "maybeCancelPriorIssuedRequest", true, "OLD-UUID",
				null);
		verify(credManager, times(1)).updateEventProcessingStatus(eq("OLD-UUID"), eq("INVALID"),
				eq("CREDENTIAL_STATUS_UPDATE"));
	}
}
