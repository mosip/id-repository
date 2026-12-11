package io.mosip.idrepository.credential.request.service.impl;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import io.mosip.idrepository.core.helper.AuditHelper;
import io.mosip.idrepository.core.util.EnvUtil;
import io.mosip.idrepository.credential.request.dao.CredentialDao;
import io.mosip.idrepository.credential.request.dto.CredentialStatusEvent;
import io.mosip.idrepository.credential.request.dto.Event;
import io.mosip.idrepository.credential.request.entity.CredentialEntity;

/**
 * Partner status callbacks: print sends {@code RECEIVED} then {@code PRINTED}. When {@code RECEIVED}
 * lands after the row is {@code ISSUED}, the following {@code PRINTED} must still be applied.
 */
@RunWith(MockitoJUnitRunner.class)
public class CredentialRequestServiceImplStatusUpdateTest {

	private static final String REQUEST_ID = "6f0849ba-ac03-452b-b72f-e18615b69e93";

	@InjectMocks
	private CredentialRequestServiceImpl credentialRequestService;

	@Mock
	private CredentialDao credentialDao;

	@Mock
	private AuditHelper auditHelper;

	private String previousDateTimePattern;

	private CredentialEntity row;

	@Before
	public void before() {
		previousDateTimePattern = EnvUtil.getDateTimePattern();
		EnvUtil.setDateTimePattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'");
		row = new CredentialEntity();
		row.setRequestId(REQUEST_ID);
		when(credentialDao.findById(REQUEST_ID)).thenReturn(Optional.of(row));
	}

	@After
	public void after() {
		EnvUtil.setDateTimePattern(previousDateTimePattern);
	}

	/** Verifies that a partner callback persists the transition from {@code ISSUED} to {@code RECEIVED}. */
	@Test
	public void issuedAcceptsPartnerStatus() throws Exception {
		row.setStatusCode("ISSUED");
		credentialRequestService.updateCredentialStatus(event("RECEIVED"));
		assertEquals("RECEIVED", row.getStatusCode());
		verify(credentialDao).save(row);
	}

	/** Verifies that a {@code PRINTED} callback advances a request from {@code RECEIVED}. */
	@Test
	public void partnerStatusAcceptsNextPartnerStatus() throws Exception {
		row.setStatusCode("ISSUED");
		credentialRequestService.updateCredentialStatus(event("RECEIVED"));
		credentialRequestService.updateCredentialStatus(event("PRINTED"));
		assertEquals("PRINTED", row.getStatusCode());
	}

	/** Verifies that a {@code RECEIVED} callback leaves a {@code NEW} request untouched and skips saving. */
	@Test
	public void newIsNotOverwrittenByPartner() throws Exception {
		assertNotOverwritten("NEW", "RECEIVED");
	}

	/** Verifies that a {@code PRINTED} callback leaves a {@code CANCELLED} request untouched and skips saving. */
	@Test
	public void cancelledIsNotOverwrittenByPartner() throws Exception {
		assertNotOverwritten("CANCELLED", "PRINTED");
	}

	/** Verifies that a {@code STORED} callback leaves a {@code FAILED} request untouched and skips saving. */
	@Test
	public void failedIsNotOverwrittenByPartner() throws Exception {
		assertNotOverwritten("FAILED", "STORED");
	}

	/** Verifies that a {@code STORED} callback leaves a {@code RETRY} request untouched and skips saving. */
	@Test
	public void retryIsNotOverwrittenByPartner() throws Exception {
		assertNotOverwritten("RETRY", "STORED");
	}

	/** Verifies that a partner callback carrying the internal status {@code ISSUED} is ignored. */
	@Test
	public void partnerCannotSetInternalStatus() throws Exception {
		assertNotOverwritten("RECEIVED", "ISSUED");
	}

	/** Verifies that a duplicate {@code PRINTED} callback does not trigger another save. */
	@Test
	public void sameStatusIsIgnored() throws Exception {
		assertNotOverwritten("PRINTED", "PRINTED");
	}

	private void assertNotOverwritten(String current, String eventStatus) throws Exception {
		row.setStatusCode(current);
		credentialRequestService.updateCredentialStatus(event(eventStatus));
		assertEquals(current, row.getStatusCode());
		verify(credentialDao, never()).save(any());
	}

	private CredentialStatusEvent event(String status) {
		Event event = new Event();
		event.setRequestId(REQUEST_ID);
		event.setStatus(status);
		CredentialStatusEvent statusEvent = new CredentialStatusEvent();
		statusEvent.setEvent(event);
		return statusEvent;
	}
}
