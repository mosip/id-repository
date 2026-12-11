package io.mosip.idrepository.credential.request.service.impl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.Optional;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.mosip.idrepository.core.dto.CredentialIssueRequest;
import io.mosip.idrepository.core.dto.CredentialIssueResponse;
import io.mosip.idrepository.core.helper.AuditHelper;
import io.mosip.idrepository.credential.request.constant.CredentialRequestErrorCodes;
import io.mosip.idrepository.credential.request.dao.CredentialDao;
import io.mosip.idrepository.credential.request.entity.CredentialEntity;
import io.mosip.idrepository.pipeline.CredentialIssuanceProcessor;
import io.mosip.kernel.core.http.ResponseWrapper;

/**
 * {@code createCredentialIssuanceByRid}: a reprocessed packet makes registration processor's print
 * stage send the same {@code <RID>-PDF} request id again. A finished request must be re-queued
 * under that id; a request that is still queued must be rejected.
 */
@RunWith(MockitoJUnitRunner.class)
public class CredentialRequestServiceImplCreateByRidTest {

	private static final String REQUEST_ID = "11432113871275020261211053340-PDF";

	private static final String PAYLOAD = "{\"id\":\"uin\"}";

	@InjectMocks
	private CredentialRequestServiceImpl credentialRequestService;

	@Mock
	private CredentialDao credentialDao;

	@Mock
	private ObjectMapper mapper;

	@Mock
	private CredentialIssuanceProcessor credentialIssuanceProcessor;

	@Mock
	private AuditHelper auditHelper;

	private CredentialIssueRequest request;

	@Before
	public void before() throws Exception {
		request = new CredentialIssueRequest();
		request.setId("1234567890");
		request.setCredentialType("euin");
		request.setIssuer("mpartner-default-print");
		when(mapper.writeValueAsString(request)).thenReturn(PAYLOAD);
	}

	/** Verifies that a request id seen for the first time is saved as {@code NEW} and issued. */
	@Test
	public void newRequestIdIsCreatedAndIssued() {
		when(credentialDao.findById(REQUEST_ID)).thenReturn(Optional.empty());

		ResponseWrapper<CredentialIssueResponse> response = credentialRequestService
				.createCredentialIssuanceByRid(request, REQUEST_ID);

		assertTrue(response.getErrors().isEmpty());
		assertEquals(REQUEST_ID, response.getResponse().getRequestId());
		ArgumentCaptor<CredentialEntity> saved = ArgumentCaptor.forClass(CredentialEntity.class);
		verify(credentialDao).save(saved.capture());
		assertEquals(REQUEST_ID, saved.getValue().getRequestId());
		assertEquals("NEW", saved.getValue().getStatusCode());
		assertEquals(PAYLOAD, saved.getValue().getRequest());
		verify(credentialIssuanceProcessor).issueByRequestId(REQUEST_ID);
	}

	/** Verifies that a {@code NEW} request with the same id is rejected and left untouched. */
	@Test
	public void queuedNewRequestIsRejected() {
		assertRejected("NEW");
	}

	/** Verifies that a {@code RETRY} request with the same id is rejected and left untouched. */
	@Test
	public void queuedRetryRequestIsRejected() {
		assertRejected("RETRY");
	}

	/** Verifies that an {@code ISSUED} request is re-queued under the same id. */
	@Test
	public void issuedRequestIsRequeued() {
		assertRequeued("ISSUED");
	}

	/** Verifies that a print partner's final {@code PRINTED} status is re-queued under the same id. */
	@Test
	public void printedRequestIsRequeued() {
		assertRequeued("PRINTED");
	}

	/** Verifies that a {@code FAILED} request is re-queued under the same id. */
	@Test
	public void failedRequestIsRequeued() {
		assertRequeued("FAILED");
	}

	private void assertRejected(String status) {
		CredentialEntity row = existingRow(status);

		ResponseWrapper<CredentialIssueResponse> response = credentialRequestService
				.createCredentialIssuanceByRid(request, REQUEST_ID);

		assertEquals(1, response.getErrors().size());
		assertEquals(CredentialRequestErrorCodes.REQUEST_ID_ALREADY_EXISTS.getErrorCode(),
				response.getErrors().get(0).getErrorCode());
		assertNull(response.getResponse());
		assertEquals(status, row.getStatusCode());
		assertEquals("old", row.getRequest());
		verify(credentialDao, never()).save(any());
		verify(credentialIssuanceProcessor, never()).issueByRequestId(any());
	}

	private void assertRequeued(String status) {
		CredentialEntity row = existingRow(status);
		LocalDateTime created = row.getCreateDateTime();

		ResponseWrapper<CredentialIssueResponse> response = credentialRequestService
				.createCredentialIssuanceByRid(request, REQUEST_ID);

		assertTrue(response.getErrors().isEmpty());
		assertEquals(REQUEST_ID, response.getResponse().getRequestId());
		verify(credentialDao).save(row);
		assertEquals(REQUEST_ID, row.getRequestId());
		assertEquals("NEW", row.getStatusCode());
		assertEquals(PAYLOAD, row.getRequest());
		assertEquals(Integer.valueOf(0), row.getRetryCount());
		assertNull(row.getCredentialId());
		assertNull(row.getDataShareUrl());
		assertNull(row.getSignature());
		assertNull(row.getIssuanceDate());
		assertEquals(created, row.getCreateDateTime());
		verify(credentialIssuanceProcessor).issueByRequestId(REQUEST_ID);
	}

	private CredentialEntity existingRow(String status) {
		CredentialEntity row = new CredentialEntity();
		row.setRequestId(REQUEST_ID);
		row.setStatusCode(status);
		row.setRequest("old");
		row.setCredentialId("old-credential-id");
		row.setDataShareUrl("https://datashare/old");
		row.setSignature("old-signature");
		row.setIssuanceDate(LocalDateTime.of(2026, 12, 11, 5, 30));
		row.setRetryCount(3);
		row.setCreateDateTime(LocalDateTime.of(2026, 12, 11, 5, 30));
		when(credentialDao.findById(REQUEST_ID)).thenReturn(Optional.of(row));
		return row;
	}
}
