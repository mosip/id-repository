package io.mosip.idrepository.manager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.test.util.ReflectionTestUtils;

import io.mosip.idrepository.core.constant.CredentialRequestStatusLifecycle;
import io.mosip.idrepository.core.entity.CredentialRequestStatus;
import io.mosip.idrepository.core.repository.CredentialRequestStatusRepo;
import io.mosip.idrepository.core.repository.UinHashSaltRepo;
import io.mosip.idrepository.core.security.IdRepoSecurityManager;
import io.mosip.idrepository.core.util.DummyPartnerCheckUtil;
import io.mosip.idrepository.core.util.EnvUtil;
import io.mosip.idrepository.credential.request.dao.CredentialDao;

/**
 * An identity update must re-issue the UIN credential under an unused request id. Reusing the id
 * of the previous issuance is rejected by credreq, so IDA would keep the old identity data.
 */
@RunWith(MockitoJUnitRunner.class)
public class CredentialStatusManagerUpdateReissueTest {

	private static final String UIN = "3276180715";
	private static final String CREATE_RID = "10778107031039720261210172535";
	private static final String UPDATE_RID = "10778107031040220261210172744";
	private static final String ACTIVATED = "ACTIVATED";
	private static final String TOPIC = "CREDENTIAL_STATUS_UPDATE";

	@InjectMocks
	private CredentialStatusManager credentialStatusManager;

	@Mock
	private CredentialRequestStatusRepo statusRepo;

	@Mock
	private CredentialServiceManager credManager;

	@Mock
	private CredentialDao credentialDao;

	@Mock
	private UinHashSaltRepo uinHashSaltRepo;

	@Mock
	private IdRepoSecurityManager securityManager;

	@Mock
	private DummyPartnerCheckUtil dummyPartner;

	private String previousActiveStatus;

	@Before
	public void before() {
		previousActiveStatus = EnvUtil.getUinActiveStatus();
		EnvUtil.setUinActiveStatus(ACTIVATED);
		ReflectionTestUtils.setField(credentialStatusManager, "credentailStatusUpdateTopic", TOPIC);
		ReflectionTestUtils.setField(credentialStatusManager, "enableConventionBasedId", true);
		when(securityManager.getIdHashWithSaltModuloByPlainIdHash(anyString(), any())).thenReturn("hash");
		when(statusRepo.findByIndividualIdHashAndPartnerId(any(), any())).thenReturn(Optional.empty());
	}

	@After
	public void after() {
		EnvUtil.setUinActiveStatus(previousActiveStatus);
	}

	/**
	 * Verifies that reissuance uses the update registration ID and invalidates only the previous request.
	 */
	@Test
	public void updateIssuesWithUpdateRidAndCancelsPreviousRequest() {
		givenRows(row("partner-1", CREATE_RID));

		process(true, UPDATE_RID);

		assertEquals(List.of(UPDATE_RID), issuedRequestIds(1));
		verify(credManager, times(1)).updateEventProcessingStatus(CREATE_RID, "INVALID", TOPIC);
		verify(credManager, never()).updateEventProcessingStatus(eq(UPDATE_RID), anyString(), anyString());
	}

	/** Verifies that reissuance generates a new request ID when the supplied registration ID is in use. */
	@Test
	public void updateWithAlreadyUsedRidIssuesWithGeneratedId() {
		givenRows(row("partner-1", CREATE_RID));
		when(credentialDao.existsById(CREATE_RID)).thenReturn(true);

		process(true, CREATE_RID);

		String issued = issuedRequestIds(1).get(0);
		assertNotNull(issued);
		assertNotEquals(CREATE_RID, issued);
	}

	/** Verifies that reissuance generates a new request ID when the update has no registration ID. */
	@Test
	public void updateWithoutRegistrationIdIssuesWithGeneratedId() {
		givenRows(row("partner-1", CREATE_RID));

		process(true, null);

		String issued = issuedRequestIds(1).get(0);
		assertNotNull(issued);
		assertNotEquals(CREATE_RID, issued);
	}

	/**
	 * Verifies that disabling convention-based IDs makes reissuance use a generated ID
	 * distinct from both the update registration ID and the previous request ID.
	 */
	@Test
	public void updateWithConventionBasedIdDisabledIssuesWithGeneratedId() {
		ReflectionTestUtils.setField(credentialStatusManager, "enableConventionBasedId", false);
		givenRows(row("partner-1", "prior-uuid"));

		process(true, UPDATE_RID);

		String issued = issuedRequestIds(1).get(0);
		assertNotNull(issued);
		assertNotEquals(UPDATE_RID, issued);
		assertNotEquals("prior-uuid", issued);
	}

	/**
	 * Verifies that the first partner uses the update registration ID and the second partner
	 * gets a new request ID once that registration ID is in use.
	 */
	@Test
	public void updateWithTwoPartnerRowsUsesDifferentIds() {
		givenRows(row("partner-1", CREATE_RID), row("partner-2", "other-prior"));
		// The first issuance stores the RID, so it is taken when the second row is processed.
		when(credentialDao.existsById(UPDATE_RID)).thenReturn(false, true);

		process(true, UPDATE_RID);

		List<String> issued = issuedRequestIds(2);
		assertEquals(UPDATE_RID, issued.get(0));
		assertNotNull(issued.get(1));
		assertNotEquals(UPDATE_RID, issued.get(1));
		assertNotEquals("other-prior", issued.get(1));
	}

	/** Verifies that initial issuance uses the existing row's request ID and skips cancellation. */
	@Test
	public void createKeepsRowRequestIdAndDoesNotCancel() {
		givenRows(row("partner-1", CREATE_RID));

		process(false, CREATE_RID);

		assertEquals(List.of(CREATE_RID), issuedRequestIds(1));
		verify(credManager, never()).updateEventProcessingStatus(any(), any(), any());
	}

	private void process(boolean isUpdate, String requestId) {
		credentialStatusManager.processSynchronouslyAfterIssueCredential(UIN, "encrypted", ACTIVATED, null, isUpdate,
				requestId);
	}

	private void givenRows(CredentialRequestStatus... rows) {
		when(statusRepo.findByIndividualIdHash("hash")).thenReturn(Arrays.asList(rows));
	}

	private CredentialRequestStatus row(String partnerId, String requestId) {
		CredentialRequestStatus row = new CredentialRequestStatus();
		row.setIndividualIdHash("hash");
		row.setPartnerId(partnerId);
		row.setRequestId(requestId);
		row.setStatus(CredentialRequestStatusLifecycle.NEW.toString());
		return row;
	}

	private List<String> issuedRequestIds(int count) {
		ArgumentCaptor<String> requestId = ArgumentCaptor.forClass(String.class);
		verify(credManager, times(count)).notifyUinCredential(eq(UIN), any(), eq(ACTIVATED), anyBoolean(), any(), any(),
				any(), any(), any(), requestId.capture());
		return requestId.getAllValues();
	}
}
