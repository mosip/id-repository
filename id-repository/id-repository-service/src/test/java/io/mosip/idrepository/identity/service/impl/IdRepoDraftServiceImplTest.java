package io.mosip.idrepository.identity.service.impl;

import static io.mosip.idrepository.core.constant.IdRepoConstants.FINGER_EXTRACTION_FORMAT;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import org.apache.commons.io.IOUtils;
import org.hibernate.exception.JDBCConnectionException;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;

import io.mosip.idrepository.core.constant.IdRepoErrorConstants;
import io.mosip.idrepository.core.dto.DocumentsDTO;
import io.mosip.idrepository.core.dto.IdRequestDTO;
import io.mosip.idrepository.core.dto.IdResponseDTO;
import io.mosip.idrepository.core.dto.RequestDTO;
import io.mosip.idrepository.core.exception.IdRepoAppException;
import io.mosip.idrepository.core.repository.CredentialRequestStatusRepo;
import io.mosip.idrepository.core.repository.UinEncryptSaltRepo;
import io.mosip.idrepository.core.repository.UinHashSaltRepo;
import io.mosip.idrepository.core.security.IdRepoSecurityManager;
import io.mosip.idrepository.core.util.DummyPartnerCheckUtil;
import io.mosip.idrepository.identity.entity.Uin;
import io.mosip.idrepository.identity.entity.UinBiometric;
import io.mosip.idrepository.identity.entity.UinBiometricDraft;
import io.mosip.idrepository.identity.entity.UinBiometricHistory;
import io.mosip.idrepository.identity.entity.UinDocument;
import io.mosip.idrepository.identity.entity.UinDocumentDraft;
import io.mosip.idrepository.identity.entity.UinDocumentHistory;
import io.mosip.idrepository.identity.entity.UinDraft;
import io.mosip.idrepository.identity.helper.AnonymousProfileHelper;
import io.mosip.idrepository.identity.helper.IdRepoServiceHelper;
import io.mosip.idrepository.identity.helper.ObjectStoreHelper;
import io.mosip.idrepository.identity.helper.VidDraftHelper;
import io.mosip.idrepository.identity.repository.IdentityUpdateTrackerRepo;
import io.mosip.idrepository.identity.repository.UinBiometricDraftRepo;
import io.mosip.idrepository.identity.repository.UinBiometricHistoryRepo;
import io.mosip.idrepository.identity.repository.UinBiometricRepo;
import io.mosip.idrepository.identity.repository.UinDocumentDraftRepo;
import io.mosip.idrepository.identity.repository.UinDocumentHistoryRepo;
import io.mosip.idrepository.identity.repository.UinDocumentRepo;
import io.mosip.idrepository.identity.repository.UinDraftRepo;
import io.mosip.idrepository.identity.repository.UinHistoryRepo;
import io.mosip.idrepository.identity.repository.UinRepo;
import io.mosip.idrepository.identity.validator.IdRequestValidator;
import io.mosip.idrepository.manager.CredentialStatusManager;
import io.mosip.kernel.cbeffutil.impl.CbeffImpl;
import io.mosip.kernel.core.util.CryptoUtil;

@RunWith(MockitoJUnitRunner.Silent.class)
public class IdRepoDraftServiceImplTest {

	private final ObjectMapper mapper = new ObjectMapper()
			.disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).findAndRegisterModules();

	@InjectMocks
	private IdRepoDraftServiceImpl idRepoServiceImpl;

	@Mock
	private CbeffImpl cbeffUtil;

	@Mock
	private IdRequestValidator validator;

	@Mock
	private UinBiometricRepo uinBiometricRepo;

	@Mock
	private UinDocumentRepo uinDocumentRepo;

	@Mock
	private VidDraftHelper vidDraftHelper;

	@Mock
	private IdRepoServiceHelper idRepoServiceHelper;

	@Mock
	private IdRepoProxyServiceImpl proxyService;

	@Mock
	private IdRepoSecurityManager securityManager;

	@Mock
	private UinBiometricHistoryRepo uinBioHRepo;

	@Mock
	private UinDocumentHistoryRepo uinDocHRepo;

	@Mock
	private UinRepo uinRepo;

	@Mock
	private UinDraftRepo uinDraftRepo;

	@Mock
	private TransactionTemplate transactionTemplate;

	@Mock
	private UinHistoryRepo uinHistoryRepo;

	@Mock
	private UinHashSaltRepo uinHashSaltRepo;

	@Mock
	private UinEncryptSaltRepo uinEncryptSaltRepo;

	@Mock
	private CredentialRequestStatusRepo credRequestRepo;

	@Mock
	private ObjectStoreHelper objectStoreHelper;

	@Mock
	private AnonymousProfileHelper anonymousProfileHelper;

	@Mock
	private DummyPartnerCheckUtil dummyPartner;

	@Mock
	private UinBiometricDraftRepo uinBiometricDraftRepo;

	@Mock
	private UinDocumentDraftRepo uinDocumentDraftRepo;

	@Mock
	private IdentityUpdateTrackerRepo identityUpdateTracker;

	@Mock
	private CredentialStatusManager credentialStatusManager;

	@Before
	public void setUp() {
		ReflectionTestUtils.setField(idRepoServiceImpl, "mapper", mapper);
		ReflectionTestUtils.setField(idRepoServiceImpl, "uinPath", "identity.UIN");
		ReflectionTestUtils.setField(idRepoServiceImpl, "bioAttributes",
				List.of("individualBiometrics", "parentOrGuardianBiometrics"));
		ReflectionTestUtils.setField(idRepoServiceImpl, IdRepoServiceImpl.class,
				"credentialStatusManager", credentialStatusManager, CredentialStatusManager.class);
		when(transactionTemplate.execute(any())).thenAnswer(invocation ->
				invocation.<TransactionCallback<?>>getArgument(0).doInTransaction(null));
		doAnswer(invocation -> {
			invocation.<Consumer<TransactionStatus>>getArgument(0).accept(null);
			return null;
		}).when(transactionTemplate).executeWithoutResult(any());
	}

	@Test
	public void should_discardDraftV2_keepDbRecords_when_demographicDeleteFails_afterBioDelete()
			throws IdRepoAppException {
		when(uinDraftRepo.existsByRegId(anyString())).thenReturn(true);
		when(objectStoreHelper.getRidHash(anyString())).thenReturn("RID_HASH_TEST");
		doThrow(new IdRepoAppException(IdRepoErrorConstants.DRAFT_OBJECT_DELETE_FAILED.getErrorCode(),
				IdRepoErrorConstants.DRAFT_OBJECT_DELETE_FAILED.getErrorMessage()))
				.when(objectStoreHelper).deleteAllDraftDemographics(anyString());

		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.discardDraftV2("1234567890"));

		assertEquals(IdRepoErrorConstants.DRAFT_OBJECT_DELETE_FAILED.getErrorCode(), thrown.getErrorCode());
		verify(objectStoreHelper).deleteAllDraftBiometrics("RID_HASH_TEST");
		verify(uinDraftRepo, never()).deleteByRegId(anyString());
		verify(uinBiometricDraftRepo, never()).deleteByRegId(anyString());
		verify(uinDocumentDraftRepo, never()).deleteByRegId(anyString());
	}

	@Test
	public void should_throwDatabaseAccessError_when_discardDraftV2_dbDeleteFails_afterS3()
			throws IdRepoAppException {
		when(uinDraftRepo.existsByRegId(anyString())).thenReturn(true);
		when(objectStoreHelper.getRidHash(anyString())).thenReturn("RID_HASH_TEST");
		doAnswer(invocation -> {
			java.util.function.Consumer<org.springframework.transaction.TransactionStatus> action = invocation.getArgument(0);
			action.accept(null);
			return null;
		}).when(transactionTemplate).executeWithoutResult(any());
		doThrow(JDBCConnectionException.class).when(uinDraftRepo).deleteByRegId(anyString());

		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.discardDraftV2("1234567890"));

		assertEquals(IdRepoErrorConstants.DATABASE_ACCESS_ERROR.getErrorCode(), thrown.getErrorCode());
		verify(objectStoreHelper).deleteAllDraftBiometrics("RID_HASH_TEST");
		verify(objectStoreHelper).deleteAllDraftDemographics("RID_HASH_TEST");
	}

	@Test
	public void testPublishDocuments() {
		final Uin uinObject = new Uin();
		uinObject.setUinRefId("1234567890");
		UinDraft uin = new UinDraft();
		UinDocumentDraft document = new UinDocumentDraft();
		document.setDoccatCode("ProofOfIdentity");
		document.setDocHash("3A6EB0790F39AC87C94F3856B2DD2C5D110E6811602261A9A923D3BB23ADC8B7");
		document.setDocId("1234");
		document.setDocName("name");
		List<UinDocumentDraft> listdocs = new ArrayList<UinDocumentDraft>();
		listdocs.add(document);
		uin.setDocuments(listdocs);
		List<UinBiometricDraft> biometrics = new ArrayList<UinBiometricDraft>();
		UinBiometricDraft biometric = new UinBiometricDraft();
		biometric.setBiometricFileType("individualBiometrics");
		biometric.setBiometricFileHash("A2C07E94066BE52308E96ABAD995035E62985A1B0D8837E9ACAB47F8F8A52014");
		biometric.setBioFileId("1234");
		biometric.setBiometricFileName("name");
		biometrics.add(biometric);
		uin.setBiometrics(biometrics);
		ReflectionTestUtils.invokeMethod(idRepoServiceImpl, "publishDocuments", uin, uinObject);
		verify(uinBiometricRepo).saveAll(any());
		verify(uinDocumentRepo).saveAll(any());
		ArgumentCaptor<UinBiometricHistory> history =
				ArgumentCaptor.forClass(UinBiometricHistory.class);
		Mockito.verify(uinBioHRepo).save(history.capture());
		assertEquals(uinObject.getUinRefId(), history.getValue().getUinRefId());
		assertEquals(biometric.getBioFileId(), history.getValue().getBioFileId());
		assertEquals(biometric.getBiometricFileType(), history.getValue().getBiometricFileType());
		assertEquals(biometric.getBiometricFileHash(), history.getValue().getBiometricFileHash());
		assertNotNull(history.getValue().getEffectiveDateTime());
		ArgumentCaptor<UinDocumentHistory> documentHistory =
				ArgumentCaptor.forClass(UinDocumentHistory.class);
		Mockito.verify(uinDocHRepo).save(documentHistory.capture());
		assertEquals(uinObject.getUinRefId(), documentHistory.getValue().getUinRefId());
		assertEquals(document.getDoccatCode(), documentHistory.getValue().getDoccatCode());
		assertEquals(document.getDocId(), documentHistory.getValue().getDocId());
		assertEquals(document.getDocHash(), documentHistory.getValue().getDocHash());
		assertNotNull(documentHistory.getValue().getEffectiveDateTime());
	}

	@Test
	public void testPublishDocuments_ignoresDuplicateBioRows_andStillSavesDocuments() {
		final Uin uinObject = new Uin();
		uinObject.setUinRefId("1234567890");
		UinDraft uin = new UinDraft();
		UinDocumentDraft document = new UinDocumentDraft();
		document.setDoccatCode("ProofOfIdentity");
		document.setDocHash("3A6EB0790F39AC87C94F3856B2DD2C5D110E6811602261A9A923D3BB23ADC8B7");
		document.setDocId("1234");
		document.setDocName("name");
		uin.setDocuments(new ArrayList<>(List.of(document)));
		UinBiometricDraft biometric = new UinBiometricDraft();
		biometric.setBiometricFileType("individualBiometrics");
		biometric.setBiometricFileHash("A2C07E94066BE52308E96ABAD995035E62985A1B0D8837E9ACAB47F8F8A52014");
		biometric.setBioFileId("1234");
		biometric.setBiometricFileName("name");
		uin.setBiometrics(new ArrayList<>(List.of(biometric)));
		when(uinBiometricRepo.saveAll(any())).thenThrow(new DataIntegrityViolationException("uk_uinb"));

		ReflectionTestUtils.invokeMethod(idRepoServiceImpl, "publishDocuments", uin, uinObject);

		verify(uinBiometricRepo).saveAll(any());
		verify(uinDocumentRepo).saveAll(any());
		verify(uinBioHRepo, never()).save(any());
	}

	@Test
	public void testPublishDocuments_ignoresDuplicateDocRows() {
		final Uin uinObject = new Uin();
		uinObject.setUinRefId("1234567890");
		UinDraft uin = new UinDraft();
		UinDocumentDraft document = new UinDocumentDraft();
		document.setDoccatCode("ProofOfIdentity");
		document.setDocHash("3A6EB0790F39AC87C94F3856B2DD2C5D110E6811602261A9A923D3BB23ADC8B7");
		document.setDocId("1234");
		document.setDocName("name");
		uin.setDocuments(new ArrayList<>(List.of(document)));
		UinBiometricDraft biometric = new UinBiometricDraft();
		biometric.setBiometricFileType("individualBiometrics");
		biometric.setBiometricFileHash("A2C07E94066BE52308E96ABAD995035E62985A1B0D8837E9ACAB47F8F8A52014");
		biometric.setBioFileId("1234");
		biometric.setBiometricFileName("name");
		uin.setBiometrics(new ArrayList<>(List.of(biometric)));
		when(uinDocumentRepo.saveAll(any())).thenThrow(new DataIntegrityViolationException("uk_uind"));

		ReflectionTestUtils.invokeMethod(idRepoServiceImpl, "publishDocuments", uin, uinObject);

		verify(uinBiometricRepo).saveAll(any());
		verify(uinDocumentRepo).saveAll(any());
		verify(uinDocHRepo, never()).save(any());
	}

	@Test
	public void should_throwDraftUinDataNotFound_when_updateDraftUinData_uinDataIsNull() throws IdRepoAppException {
		UinDraft draft = new UinDraft();
		draft.setRegId("REG123");
		draft.setStatusCode("DRAFT");
		draft.setUin(null);
		draft.setUinHash(null);
		draft.setUinData(null);
		when(uinDraftRepo.findByRegId("REG123")).thenReturn(Optional.of(draft));

		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.updateDraftUinData("REG123", "274390482564"));

		assertEquals(IdRepoErrorConstants.DRAFT_UIN_DATA_NOT_FOUND.getErrorCode(), thrown.getErrorCode());
		assertEquals(IdRepoErrorConstants.DRAFT_UIN_DATA_NOT_FOUND.getErrorMessage(), thrown.getErrorText());
		assertEquals("IDR-IDC-022", thrown.getErrorCode());
		assertNull(draft.getUin());
		assertNull(draft.getUinHash());
		assertNull(draft.getUinData());
		verify(uinRepo, never()).existsByUinHash(any());
		verify(uinRepo, never()).findByUinHash(any());
		verify(securityManager, never()).encryptWithSalt(any(), any(), any());
		verify(uinDraftRepo, never()).flush();
		verify(uinDraftRepo, never()).save(any());
	}

	@Test
	public void should_returnBiometricsOnly_fromDraftPath_when_typeIsBiometrics()
			throws IdRepoAppException, IOException {
		UinDraft draft = buildMinimalDraft();
		when(uinDraftRepo.findByRegId(any())).thenReturn(Optional.of(draft));
		stubDraftObjectStoreReads();

		IdResponseDTO response = idRepoServiceImpl.getDraftV2("1234567890", new HashMap<>(), "biometrics");

		assertEquals("DRAFTED", response.getResponse().getStatus());
		assertNull(response.getResponse().getIdentity());
		assertEquals(1, response.getResponse().getDocuments().size());
		assertEquals("individualBiometrics", response.getResponse().getDocuments().get(0).getCategory());
		assertEquals(CryptoUtil.encodeToURLSafeBase64("extracted-cbeff".getBytes()),
				response.getResponse().getDocuments().get(0).getValue());
		verify(objectStoreHelper).getDraftBiometricObject("RID_HASH_TEST", "1234");
		verify(proxyService).getBiometricsForRequestedFormatsDraft(eq("RID_HASH_TEST"), eq("1234"), any(), any());
		verify(objectStoreHelper, never()).getDraftDemographicObject(anyString(), anyString());
		verify(objectStoreHelper, never()).getBiometricObject(anyString(), anyString());
	}

	@Test
	public void should_returnSupportingDocumentsOnly_fromDraftPath_when_typeIsSupportingDocuments()
			throws IdRepoAppException, IOException {
		UinDraft draft = buildMinimalDraft();
		when(uinDraftRepo.findByRegId(any())).thenReturn(Optional.of(draft));
		stubDraftObjectStoreReads();

		IdResponseDTO response = idRepoServiceImpl.getDraftV2("1234567890", new HashMap<>(), "supportingDocuments");

		assertEquals("DRAFTED", response.getResponse().getStatus());
		assertNull(response.getResponse().getIdentity());
		assertEquals(1, response.getResponse().getDocuments().size());
		assertEquals("ProofOfIdentity", response.getResponse().getDocuments().get(0).getCategory());
		assertEquals(CryptoUtil.encodeToURLSafeBase64("doc-bytes".getBytes()),
				response.getResponse().getDocuments().get(0).getValue());
		verify(objectStoreHelper).getDraftDemographicObject("RID_HASH_TEST", "1236");
		verify(objectStoreHelper, never()).getDraftBiometricObject(anyString(), anyString());
		verify(objectStoreHelper, never()).getDemographicObject(anyString(), anyString());
	}

	@Test
	public void should_returnIdentityAndDraftFiles_when_typeIsAll() throws IdRepoAppException, IOException {
		UinDraft draft = buildMinimalDraft();
		when(uinDraftRepo.findByRegId(any())).thenReturn(Optional.of(draft));
		stubDraftObjectStoreReads();

		IdResponseDTO response = idRepoServiceImpl.getDraftV2("1234567890", new HashMap<>(), "all");

		assertEquals("DRAFTED", response.getResponse().getStatus());
		assertEquals(List.of("x", "y"), response.getResponse().getVerifiedAttributes());
		assertNotNull(response.getResponse().getIdentity());
		assertEquals(2, response.getResponse().getDocuments().size());
		assertEquals("individualBiometrics", response.getResponse().getDocuments().get(0).getCategory());
		assertEquals("ProofOfIdentity", response.getResponse().getDocuments().get(1).getCategory());
		verify(objectStoreHelper).getDraftBiometricObject("RID_HASH_TEST", "1234");
		verify(objectStoreHelper).getDraftDemographicObject("RID_HASH_TEST", "1236");
		verify(objectStoreHelper, never()).getBiometricObject(anyString(), anyString());
		verify(objectStoreHelper, never()).getDemographicObject(anyString(), anyString());
	}

	@Test
	public void should_returnFullDraft_when_typeIsNullOrBlank() throws IdRepoAppException, IOException {
		UinDraft draft = buildMinimalDraft();
		when(uinDraftRepo.findByRegId(any())).thenReturn(Optional.of(draft));
		stubDraftObjectStoreReads();

		IdResponseDTO nullType = idRepoServiceImpl.getDraftV2("1234567890", new HashMap<>(), null);
		IdResponseDTO blankType = idRepoServiceImpl.getDraftV2("1234567890", new HashMap<>(), "  ");

		assertEquals("DRAFTED", nullType.getResponse().getStatus());
		assertEquals(List.of("x", "y"), nullType.getResponse().getVerifiedAttributes());
		assertEquals(2, nullType.getResponse().getDocuments().size());
		assertEquals("DRAFTED", blankType.getResponse().getStatus());
		assertEquals(List.of("x", "y"), blankType.getResponse().getVerifiedAttributes());
		assertEquals(2, blankType.getResponse().getDocuments().size());
	}

	@Test
	public void should_treatTypeAsDemographics_when_getDraftV2_typeIsMixedCaseWithPadding()
			throws IdRepoAppException, IOException {
		UinDraft draft = buildMinimalDraft();
		when(uinDraftRepo.findByRegId(any())).thenReturn(Optional.of(draft));
		stubDraftObjectStoreReads();

		IdResponseDTO response = idRepoServiceImpl.getDraftV2("1234567890", new HashMap<>(), " DEMOGRAPHICS ");

		assertEquals("DRAFTED", response.getResponse().getStatus());
		assertNotNull(response.getResponse().getIdentity());
		assertTrue(response.getResponse().getDocuments() == null
				|| response.getResponse().getDocuments().isEmpty());
		verify(objectStoreHelper, never()).getDraftBiometricObject(anyString(), anyString());
		verify(objectStoreHelper, never()).getDraftDemographicObject(anyString(), anyString());
	}

	@Test
	public void should_skipFileReads_when_getDraftV2_collectionsAreNull() throws IdRepoAppException, IOException {
		UinDraft draft = buildMinimalDraft();
		draft.setBiometrics(null);
		draft.setDocuments(null);
		when(uinDraftRepo.findByRegId(any())).thenReturn(Optional.of(draft));
		stubDraftObjectStoreReads();

		IdResponseDTO response = idRepoServiceImpl.getDraftV2("1234567890", new HashMap<>(), "all");

		assertEquals("DRAFTED", response.getResponse().getStatus());
		assertNotNull(response.getResponse().getIdentity());
		assertTrue(response.getResponse().getDocuments() == null
				|| response.getResponse().getDocuments().isEmpty());
		verify(objectStoreHelper, never()).getDraftBiometricObject(anyString(), anyString());
		verify(objectStoreHelper, never()).getDraftDemographicObject(anyString(), anyString());
	}

	@Test
	public void should_skipSupportingDocumentReads_when_getDraftV2_documentsListIsEmpty()
			throws IdRepoAppException, IOException {
		UinDraft draft = buildMinimalDraft();
		draft.setDocuments(new ArrayList<>());
		when(uinDraftRepo.findByRegId(any())).thenReturn(Optional.of(draft));
		stubDraftObjectStoreReads();

		IdResponseDTO response = idRepoServiceImpl.getDraftV2("1234567890", new HashMap<>(), "supportingdocuments");

		assertEquals("DRAFTED", response.getResponse().getStatus());
		assertNull(response.getResponse().getIdentity());
		assertTrue(response.getResponse().getDocuments() == null
				|| response.getResponse().getDocuments().isEmpty());
		verify(objectStoreHelper, never()).getDraftDemographicObject(anyString(), anyString());
		verify(objectStoreHelper, never()).getDraftBiometricObject(anyString(), anyString());
	}

	@Test
	public void should_throwDatabaseAccessError_when_getDraftV2_jdbcException() throws IdRepoAppException {
		when(uinDraftRepo.findByRegId(any())).thenThrow(JDBCConnectionException.class);
		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.getDraftV2("1234567890", new HashMap<>(), "all"));
		assertEquals(IdRepoErrorConstants.DATABASE_ACCESS_ERROR.getErrorCode(), thrown.getErrorCode());
		verify(objectStoreHelper, never()).getRidHash(anyString());
	}

	@Test
	public void should_throwFileNotFound_when_getDraftV2_supportingDocumentMissing()
			throws IdRepoAppException, IOException {
		UinDraft draft = buildMinimalDraft();
		when(uinDraftRepo.findByRegId(any())).thenReturn(Optional.of(draft));
		stubDraftObjectStoreReads();
		when(objectStoreHelper.getDraftDemographicObject(anyString(), anyString()))
				.thenThrow(new IdRepoAppException(IdRepoErrorConstants.FILE_NOT_FOUND));

		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.getDraftV2("1234567890", new HashMap<>(), "supportingdocuments"));
		assertEquals(IdRepoErrorConstants.FILE_NOT_FOUND.getErrorCode(), thrown.getErrorCode());
	}

	@Test
	public void should_throwFileNotFound_when_getDraftV2_biometricMissing()
			throws IdRepoAppException, IOException {
		UinDraft draft = buildMinimalDraft();
		when(uinDraftRepo.findByRegId(any())).thenReturn(Optional.of(draft));
		stubDraftObjectStoreReads();
		when(objectStoreHelper.getDraftBiometricObject(anyString(), anyString()))
				.thenThrow(new IdRepoAppException(IdRepoErrorConstants.FILE_NOT_FOUND));

		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.getDraftV2("1234567890", new HashMap<>(), "biometrics"));
		assertEquals(IdRepoErrorConstants.FILE_NOT_FOUND.getErrorCode(), thrown.getErrorCode());
		verify(objectStoreHelper, never()).getDraftDemographicObject(anyString(), anyString());
	}

	@Test
	public void should_createDraftFromLiveUin_when_generateUinFalse_and_uinProvided() throws Exception {
		when(uinHistoryRepo.existsByRegId(any())).thenReturn(false);
		when(uinDraftRepo.existsByRegId(any())).thenReturn(false);
		Uin uinEntity = buildUinEntity();
		when(uinRepo.findWithBiometricsByUinHash(any())).thenReturn(Optional.of(uinEntity));
		stubCreateDraftCrypto();
		IdResponseDTO response = idRepoServiceImpl.createDraftV2("REG123", "274390482564", false);
		assertDraftedResponse(response);
		UinDraft saved = captureSavedDraft();
		assertEquals("REG123", saved.getRegId());
		assertEquals("DRAFT", saved.getStatusCode());
		assertEquals(uinEntity.getUinHash(), saved.getUinHash());
		verify(idRepoServiceHelper, never()).generateUin();
		verify(uinRepo).findWithBiometricsByUinHash(any());
		verify(uinDraftRepo, times(1)).save(any(UinDraft.class));
	}

	@Test
	public void should_copyLiveFilesToDraft_when_createDraftV2_hasBiometricsAndDocuments()
			throws Exception {
		when(uinHistoryRepo.existsByRegId(any())).thenReturn(false);
		when(uinDraftRepo.existsByRegId(any())).thenReturn(false);
		Uin uinEntity = buildUinEntity();
		UinBiometric biometric = new UinBiometric();
		biometric.setBiometricFileType("individualBiometrics");
		biometric.setBioFileId("bio-1");
		biometric.setBiometricFileName("name");
		biometric.setBiometricFileHash("hash");
		uinEntity.setBiometrics(new ArrayList<>(List.of(biometric)));
		UinDocument document = new UinDocument();
		document.setDoccatCode("ProofOfIdentity");
		document.setDocId("doc-1");
		document.setDocName("name");
		document.setDocHash("hash");
		uinEntity.setDocuments(new ArrayList<>(List.of(document)));
		when(uinRepo.findWithBiometricsByUinHash(any())).thenReturn(Optional.of(uinEntity));
		when(securityManager.getSaltKeyForId(anyString())).thenReturn(1234);
		when(uinEncryptSaltRepo.retrieveSaltById(anyInt())).thenReturn("YWJj");
		when(securityManager.encryptWithSalt(any(), any(), any())).thenReturn("encrypted".getBytes());
		when(uinHashSaltRepo.retrieveSaltById(anyInt())).thenReturn("hashSalt");
		when(securityManager.hashwithSalt(any(), any())).thenReturn("some-hash");
		when(objectStoreHelper.getRidHash("REG123")).thenReturn("rid-hash");

		IdResponseDTO response = idRepoServiceImpl.createDraftV2("REG123", "274390482564", true);

		assertDraftedResponse(response);
		String livePrefix = uinEntity.getUinHash().split("_")[1];
		InOrder inOrder = inOrder(objectStoreHelper, uinDraftRepo);
		inOrder.verify(objectStoreHelper).copyBiometricLiveToDraft(livePrefix, "rid-hash", "bio-1");
		inOrder.verify(objectStoreHelper).copyDemographicLiveToDraft(livePrefix, "rid-hash", "doc-1");
		inOrder.verify(uinDraftRepo).save(any(UinDraft.class));
		UinDraft saved = captureSavedDraft();
		assertEquals("REG123", saved.getRegId());
		assertEquals("DRAFT", saved.getStatusCode());
		assertEquals(uinEntity.getUinHash(), saved.getUinHash());
		assertEquals("bio-1", saved.getBiometrics().get(0).getBioFileId());
		assertEquals("doc-1", saved.getDocuments().get(0).getDocId());
		verify(idRepoServiceHelper, never()).generateUin();
		verify(objectStoreHelper, times(1)).copyBiometricLiveToDraft(any(), any(), any());
		verify(objectStoreHelper, times(1)).copyDemographicLiveToDraft(any(), any(), any());
	}

	@Test
	public void should_copyDocumentsOnly_when_createDraftV2_hasNoBiometrics() throws Exception {
		when(uinHistoryRepo.existsByRegId(any())).thenReturn(false);
		when(uinDraftRepo.existsByRegId(any())).thenReturn(false);
		Uin uinEntity = buildUinEntity();
		UinDocument document = new UinDocument();
		document.setDoccatCode("ProofOfIdentity");
		document.setDocId("doc-1");
		document.setDocName("name");
		document.setDocHash("hash");
		uinEntity.setDocuments(new ArrayList<>(List.of(document)));
		when(uinRepo.findWithBiometricsByUinHash(any())).thenReturn(Optional.of(uinEntity));
		stubCreateDraftCrypto();
		when(objectStoreHelper.getRidHash("REG123")).thenReturn("rid-hash");

		IdResponseDTO response = idRepoServiceImpl.createDraftV2("REG123", "274390482564", true);

		assertDraftedResponse(response);
		String livePrefix = uinEntity.getUinHash().split("_")[1];
		verify(objectStoreHelper, never()).copyBiometricLiveToDraft(any(), any(), any());
		verify(objectStoreHelper).copyDemographicLiveToDraft(livePrefix, "rid-hash", "doc-1");
		verify(uinDraftRepo).save(any(UinDraft.class));
		UinDraft saved = captureSavedDraft();
		assertEquals("doc-1", saved.getDocuments().get(0).getDocId());
		assertTrue(saved.getBiometrics() == null || saved.getBiometrics().isEmpty());
	}

	@Test
	public void should_copyBiometricsOnly_when_createDraftV2_hasNoDocuments() throws Exception {
		when(uinHistoryRepo.existsByRegId(any())).thenReturn(false);
		when(uinDraftRepo.existsByRegId(any())).thenReturn(false);
		Uin uinEntity = buildUinEntity();
		UinBiometric biometric = new UinBiometric();
		biometric.setBiometricFileType("individualBiometrics");
		biometric.setBioFileId("bio-1");
		biometric.setBiometricFileName("name");
		biometric.setBiometricFileHash("hash");
		uinEntity.setBiometrics(new ArrayList<>(List.of(biometric)));
		when(uinRepo.findWithBiometricsByUinHash(any())).thenReturn(Optional.of(uinEntity));
		stubCreateDraftCrypto();
		when(objectStoreHelper.getRidHash("REG123")).thenReturn("rid-hash");

		IdResponseDTO response = idRepoServiceImpl.createDraftV2("REG123", "274390482564", true);

		assertDraftedResponse(response);
		String livePrefix = uinEntity.getUinHash().split("_")[1];
		verify(objectStoreHelper).copyBiometricLiveToDraft(livePrefix, "rid-hash", "bio-1");
		verify(objectStoreHelper, never()).copyDemographicLiveToDraft(any(), any(), any());
		UinDraft saved = captureSavedDraft();
		assertEquals("bio-1", saved.getBiometrics().get(0).getBioFileId());
		assertTrue(saved.getDocuments() == null || saved.getDocuments().isEmpty());
	}

	@Test
	public void should_notSaveDraft_when_createDraftV2_demographicCopyFails_afterBioCopy() throws Exception {
		when(uinHistoryRepo.existsByRegId(any())).thenReturn(false);
		when(uinDraftRepo.existsByRegId(any())).thenReturn(false);
		Uin uinEntity = buildUinEntity();
		UinBiometric biometric = new UinBiometric();
		biometric.setBiometricFileType("individualBiometrics");
		biometric.setBioFileId("bio-1");
		biometric.setBiometricFileName("name");
		biometric.setBiometricFileHash("hash");
		uinEntity.setBiometrics(new ArrayList<>(List.of(biometric)));
		UinDocument document = new UinDocument();
		document.setDoccatCode("ProofOfIdentity");
		document.setDocId("doc-1");
		document.setDocName("name");
		document.setDocHash("hash");
		uinEntity.setDocuments(new ArrayList<>(List.of(document)));
		when(uinRepo.findWithBiometricsByUinHash(any())).thenReturn(Optional.of(uinEntity));
		stubCreateDraftCrypto();
		when(objectStoreHelper.getRidHash("REG123")).thenReturn("rid-hash");
		doThrow(new IdRepoAppException(IdRepoErrorConstants.DRAFT_OBJECT_COPY_FAILED.getErrorCode(),
				IdRepoErrorConstants.DRAFT_OBJECT_COPY_FAILED.getErrorMessage()))
				.when(objectStoreHelper).copyDemographicLiveToDraft(any(), any(), any());

		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.createDraftV2("REG123", "274390482564", true));

		assertEquals(IdRepoErrorConstants.DRAFT_OBJECT_COPY_FAILED.getErrorCode(), thrown.getErrorCode());
		verify(objectStoreHelper).copyBiometricLiveToDraft(any(), any(), any());
		verify(uinDraftRepo, never()).save(any());
	}

	@Test
	public void should_notSaveDraft_when_createDraftV2_objectStoreCopyFails() throws Exception {
		when(uinHistoryRepo.existsByRegId(any())).thenReturn(false);
		when(uinDraftRepo.existsByRegId(any())).thenReturn(false);
		Uin uinEntity = buildUinEntity();
		UinBiometric biometric = new UinBiometric();
		biometric.setBiometricFileType("individualBiometrics");
		biometric.setBioFileId("bio-1");
		biometric.setBiometricFileName("name");
		biometric.setBiometricFileHash("hash");
		uinEntity.setBiometrics(new ArrayList<>(List.of(biometric)));
		when(uinRepo.findWithBiometricsByUinHash(any())).thenReturn(Optional.of(uinEntity));
		stubCreateDraftCrypto();
		when(objectStoreHelper.getRidHash("REG123")).thenReturn("rid-hash");
		doThrow(new IdRepoAppException(IdRepoErrorConstants.DRAFT_OBJECT_COPY_FAILED.getErrorCode(),
				IdRepoErrorConstants.DRAFT_OBJECT_COPY_FAILED.getErrorMessage()))
				.when(objectStoreHelper).copyBiometricLiveToDraft(any(), any(), any());

		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.createDraftV2("REG123", "274390482564", true));

		assertEquals(IdRepoErrorConstants.DRAFT_OBJECT_COPY_FAILED.getErrorCode(), thrown.getErrorCode());
		verify(uinDraftRepo, never()).save(any());
		verify(idRepoServiceHelper, never()).generateUin();
	}

	@Test
	public void should_throwUinGenerationFailed_when_createDraftV2_generateUinFails() throws Exception {
		when(uinHistoryRepo.existsByRegId(any())).thenReturn(false);
		when(uinDraftRepo.existsByRegId(any())).thenReturn(false);
		when(idRepoServiceHelper.generateUin())
				.thenThrow(new IdRepoAppException(IdRepoErrorConstants.UIN_GENERATION_FAILED));

		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.createDraftV2("REG123", null, true));

		assertEquals(IdRepoErrorConstants.UIN_GENERATION_FAILED.getErrorCode(), thrown.getErrorCode());
		verify(uinDraftRepo, never()).save(any());
		verify(objectStoreHelper, never()).copyBiometricLiveToDraft(any(), any(), any());
	}

	@Test
	public void should_throwRidOlderThanLatestProcessed_when_createDraftV2_reprocessIsNotLatest() throws IdRepoAppException {
		when(uinDraftRepo.existsByRegId(any())).thenReturn(false);
		when(uinHistoryRepo.existsByRegId(any())).thenReturn(true);
		when(uinRepo.existsByRegId(any())).thenReturn(false);

		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.createDraftV2("REG123", null, true));

		assertEquals(IdRepoErrorConstants.RID_OLDER_THAN_LATEST_PROCESSED.getErrorCode(), thrown.getErrorCode());
		verify(uinDraftRepo, never()).save(any());
		verify(idRepoServiceHelper, never()).generateUin();
	}

	@Test
	public void should_throwNoRecordFound_when_createDraftV2_reprocessLiveUinMissing() throws IdRepoAppException {
		when(uinDraftRepo.existsByRegId(any())).thenReturn(false);
		when(uinHistoryRepo.existsByRegId(any())).thenReturn(true);
		when(uinRepo.existsByRegId(any())).thenReturn(true);
		when(uinRepo.findWithBiometricsByRegId("REG123")).thenReturn(Optional.empty());

		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.createDraftV2("REG123", null, true));

		assertEquals(IdRepoErrorConstants.NO_RECORD_FOUND.getErrorCode(), thrown.getErrorCode());
		verify(uinDraftRepo, never()).save(any());
		verify(idRepoServiceHelper, never()).generateUin();
	}

	@Test
	public void should_throwUnknownError_when_createDraftV2_unexpectedRuntimeException() {
		when(uinDraftRepo.existsByRegId(any())).thenThrow(new IllegalStateException("unexpected"));

		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.createDraftV2("REG123", "274390482564", true));

		assertEquals(IdRepoErrorConstants.UNKNOWN_ERROR.getErrorCode(), thrown.getErrorCode());
		verify(uinDraftRepo, never()).save(any());
	}

	@Test
	public void should_throwRecordExists_when_updateDraftUinData_flushHitsUniqueConstraint()
			throws IdRepoAppException, IOException {
		UinDraft draft = buildMinimalDraft();
		draft.setUinHash(null);
		when(uinDraftRepo.findByRegId(anyString())).thenReturn(Optional.of(draft));
		when(uinRepo.existsByUinHash(any())).thenReturn(true);
		when(uinRepo.findByUinHash(any())).thenReturn(Optional.of(buildLiveUin()));
		when(securityManager.getSaltKeyForId(anyString())).thenReturn(1234);
		when(uinEncryptSaltRepo.retrieveSaltById(anyInt())).thenReturn("YWJj");
		when(securityManager.encryptWithSalt(any(), any(), any())).thenReturn("encrypted".getBytes());
		when(uinHashSaltRepo.retrieveSaltById(anyInt())).thenReturn("hashSalt");
		when(securityManager.hashwithSalt(any(), any())).thenReturn("some-hash");
		doThrow(new DataIntegrityViolationException("uk_uin_hash")).when(uinDraftRepo).flush();

		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.updateDraftUinData("REG123", "274390482564"));

		assertEquals(IdRepoErrorConstants.RECORD_EXISTS.getErrorCode(), thrown.getErrorCode());
	}

	@Test
	public void should_skipBackfill_when_updateDraftUinData_liveUinDataIsNull()
			throws IdRepoAppException, IOException {
		UinDraft draft = buildMinimalDraft();
		draft.setUinHash(null);
		byte[] originalUinData = draft.getUinData();
		when(uinDraftRepo.findByRegId(anyString())).thenReturn(Optional.of(draft));
		when(uinRepo.existsByUinHash(any())).thenReturn(true);
		Uin liveUin = Mockito.spy(new Uin());
		doReturn(null).when(liveUin).getUinData();
		when(uinRepo.findByUinHash(any())).thenReturn(Optional.of(liveUin));
		when(securityManager.getSaltKeyForId(anyString())).thenReturn(1234);
		when(uinEncryptSaltRepo.retrieveSaltById(anyInt())).thenReturn("YWJj");
		when(securityManager.encryptWithSalt(any(), any(), any())).thenReturn("encrypted".getBytes());
		when(uinHashSaltRepo.retrieveSaltById(anyInt())).thenReturn("hashSalt");
		when(securityManager.hashwithSalt(any(), any())).thenReturn("some-hash");

		IdResponseDTO response = idRepoServiceImpl.updateDraftUinData("REG123", "274390482564");

		assertEquals("DRAFTED", response.getResponse().getStatus());
		assertEquals("1234_some-hash", draft.getUinHash());
		assertSame(originalUinData, draft.getUinData());
		verify(uinDraftRepo).flush();
	}

	@Test
	public void should_updateDraftV2_firstLostUpdate_when_uinDataAndUinHashAreNull()
			throws IdRepoAppException, IOException {
		UinDraft draft = new UinDraft();
		draft.setRegId("1234567890");
		draft.setStatusCode("DRAFT");
		draft.setUin(null);
		draft.setUinHash(null);
		draft.setUinData(null);
		draft.setBiometrics(new ArrayList<>());
		draft.setDocuments(new ArrayList<>());
		when(uinDraftRepo.findByRegId(any())).thenReturn(Optional.of(draft));
		when(securityManager.hash(any())).thenReturn("DATAHASH");
		IdRequestDTO request = identityUpdateRequest(Map.of("email", "lost@mosip.net"));

		IdResponseDTO response = idRepoServiceImpl.updateDraftV2("1234567890", request);

		assertNotNull(response);
		assertEquals("DRAFTED", response.getResponse().getStatus());
		assertNull(draft.getUinHash());
		assertNotNull(draft.getUinData());
		Map<String, Object> stored = mapper.readValue(draft.getUinData(), new TypeReference<Map<String, Object>>() {});
		assertEquals("lost@mosip.net", stored.get("email"));
		verify(uinDraftRepo).save(draft);
		verify(identityUpdateTracker, never()).save(any());
	}

	@Test
	public void should_throwDraftUinDetailsNotFound_when_updateDraftV2_secondIdentityChange_withoutUinHash()
			throws IdRepoAppException {
		UinDraft draft = lostDraftWithUinData(Map.of("email", "first@mosip.net"));
		when(uinDraftRepo.findByRegId(any())).thenReturn(Optional.of(draft));
		IdRequestDTO request = identityUpdateRequest(Map.of("email", "second@mosip.net"));

		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.updateDraftV2("1234567890", request));

		assertEquals(IdRepoErrorConstants.DRAFT_UIN_DETAILS_NOT_FOUND.getErrorCode(), thrown.getErrorCode());
		assertEquals(IdRepoErrorConstants.DRAFT_UIN_DETAILS_NOT_FOUND.getErrorMessage(), thrown.getErrorText());
		verify(uinDraftRepo, never()).save(any());
		verify(identityUpdateTracker, never()).findById(any());
		verify(identityUpdateTracker, never()).save(any());
	}

	@Test
	public void should_updateDraftV2_when_secondCallHasSameIdentity_withoutUinHash()
			throws IdRepoAppException {
		Map<String, Object> identity = Map.of("email", "lost@mosip.net");
		UinDraft draft = lostDraftWithUinData(identity);
		when(uinDraftRepo.findByRegId(any())).thenReturn(Optional.of(draft));
		when(securityManager.hash(any())).thenReturn("DATAHASH");
		IdRequestDTO request = identityUpdateRequest(identity);

		IdResponseDTO response = idRepoServiceImpl.updateDraftV2("1234567890", request);

		assertNotNull(response);
		assertEquals("DRAFTED", response.getResponse().getStatus());
		verify(uinDraftRepo).save(draft);
		verify(identityUpdateTracker, never()).save(any());
	}

	@Test
	public void should_updateDraftV2_when_secondCallHasDocumentsOnly_withoutUinHash()
			throws IdRepoAppException {
		UinDraft draft = lostDraftWithUinData(Map.of("email", "lost@mosip.net"));
		when(uinDraftRepo.findByRegId(any())).thenReturn(Optional.of(draft));
		when(objectStoreHelper.getRidHash(anyString())).thenReturn("RID_HASH_TEST");
		IdRequestDTO request = new IdRequestDTO();
		RequestDTO req = new RequestDTO();
		req.setRegistrationId("1234567890");
		request.setRequest(req);

		IdResponseDTO response = idRepoServiceImpl.updateDraftV2("1234567890", request);

		assertNotNull(response);
		assertEquals("DRAFTED", response.getResponse().getStatus());
		verify(uinDraftRepo).save(draft);
		verify(identityUpdateTracker, never()).save(any());
	}

	@Test
	public void should_updateDraftV2_secondIdentityChange_when_uinHashIsPresent()
			throws IdRepoAppException {
		UinDraft draft = lostDraftWithUinData(Map.of("email", "first@mosip.net"));
		draft.setUinHash("123_some-hash");
		when(uinDraftRepo.findByRegId(any())).thenReturn(Optional.of(draft));
		ReflectionTestUtils.setField(idRepoServiceImpl, "identityUpdateTracker", identityUpdateTracker);
		when(identityUpdateTracker.findById(any())).thenReturn(Optional.empty());
		when(securityManager.hash(any())).thenReturn("DATAHASH");
		IdRequestDTO request = identityUpdateRequest(Map.of("email", "second@mosip.net"));

		IdResponseDTO response = idRepoServiceImpl.updateDraftV2("1234567890", request);

		assertNotNull(response);
		assertEquals("DRAFTED", response.getResponse().getStatus());
		verify(uinDraftRepo).save(draft);
		verify(identityUpdateTracker).save(any());
	}

	@Test
	public void should_notWriteLiveOrDeleteDraft_when_publishDraftV2_s3MoveFails()
			throws IOException, IdRepoAppException {
		UinDraft draft = buildMinimalDraft();
		draft.setUin("1_YWJj");
		stubPublishDraftV2(draft);
		doThrow(new IdRepoAppException(IdRepoErrorConstants.DRAFT_OBJECT_MOVE_FAILED.getErrorCode(),
				IdRepoErrorConstants.DRAFT_OBJECT_MOVE_FAILED.getErrorMessage()))
				.when(objectStoreHelper).moveAllDraftBiometricsToLive(anyString(), anyString());

		IdRepoAppException thrown = assertThrows(IdRepoAppException.class,
				() -> idRepoServiceImpl.publishDraftV2("1234567890"));

		assertEquals(IdRepoErrorConstants.DRAFT_OBJECT_MOVE_FAILED.getErrorCode(), thrown.getErrorCode());
		verify(objectStoreHelper).moveAllDraftBiometricsToLive(anyString(), anyString());
		verify(objectStoreHelper, never()).moveAllDraftDemographicsToLive(anyString(), anyString());
		verify(uinRepo, never()).save(any());
		verify(vidDraftHelper, never()).generateDraftVid(any());
		verify(vidDraftHelper, never()).activateDraftVid(any());
		verify(uinDraftRepo, never()).deleteByRegId(anyString());
		verify(uinBiometricDraftRepo, never()).deleteByRegId(anyString());
		verify(uinDocumentDraftRepo, never()).deleteByRegId(anyString());
	}

	@Test
	public void should_notWriteLiveOrDeleteDraft_when_publishDraftV2_demographicMoveFails_afterBioMove()
			throws IOException, IdRepoAppException {
		UinDraft draft = buildMinimalDraft();
		draft.setUin("1_YWJj");
		stubPublishDraftV2(draft);
		doThrow(new IdRepoAppException(IdRepoErrorConstants.DRAFT_OBJECT_MOVE_FAILED.getErrorCode(),
				IdRepoErrorConstants.DRAFT_OBJECT_MOVE_FAILED.getErrorMessage()))
				.when(objectStoreHelper).moveAllDraftDemographicsToLive(anyString(), anyString());

		IdRepoAppException thrown = assertThrows(IdRepoAppException.class,
				() -> idRepoServiceImpl.publishDraftV2("1234567890"));

		assertEquals(IdRepoErrorConstants.DRAFT_OBJECT_MOVE_FAILED.getErrorCode(), thrown.getErrorCode());
		verify(objectStoreHelper).moveAllDraftBiometricsToLive(anyString(), anyString());
		verify(uinRepo, never()).save(any());
		verify(vidDraftHelper, never()).generateDraftVid(any());
		verify(uinDraftRepo, never()).deleteByRegId(anyString());
	}

	@Test
	public void should_notDeleteDraft_when_publishDraftV2_generateVidFails_afterS3()
			throws IOException, IdRepoAppException {
		UinDraft draft = buildMinimalDraft();
		draft.setUin("1_YWJj");
		stubPublishDraftV2(draft);
		when(vidDraftHelper.generateDraftVid(any()))
				.thenThrow(new IdRepoAppException(IdRepoErrorConstants.VID_GENERATION_FAILED));

		IdRepoAppException thrown = assertThrows(IdRepoAppException.class,
				() -> idRepoServiceImpl.publishDraftV2("1234567890"));

		assertEquals(IdRepoErrorConstants.VID_GENERATION_FAILED.getErrorCode(), thrown.getErrorCode());
		verify(objectStoreHelper).moveAllDraftBiometricsToLive(anyString(), anyString());
		verify(objectStoreHelper).moveAllDraftDemographicsToLive(anyString(), anyString());
		verify(uinRepo, never()).save(any());
		verify(vidDraftHelper, never()).activateDraftVid(any());
		verify(uinDraftRepo, never()).deleteByRegId(anyString());
	}

	@Test
	public void should_notDeleteDraft_when_publishDraftV2_activateVidFails()
			throws IOException, IdRepoAppException {
		UinDraft draft = buildMinimalDraft();
		draft.setUin("1_YWJj");
		stubPublishDraftV2(draft);
		when(vidDraftHelper.generateDraftVid(any())).thenReturn("VID-1");
		doThrow(new IdRepoAppException(IdRepoErrorConstants.VID_GENERATION_FAILED))
				.when(vidDraftHelper).activateDraftVid("VID-1");

		IdRepoAppException thrown = assertThrows(IdRepoAppException.class,
				() -> idRepoServiceImpl.publishDraftV2("1234567890"));

		assertEquals(IdRepoErrorConstants.VID_GENERATION_FAILED.getErrorCode(), thrown.getErrorCode());
		verify(objectStoreHelper).moveAllDraftBiometricsToLive(anyString(), anyString());
		verify(objectStoreHelper).moveAllDraftDemographicsToLive(anyString(), anyString());
		verify(uinRepo).save(any());
		verify(uinDraftRepo, never()).deleteByRegId(anyString());
		verify(uinBiometricDraftRepo, never()).deleteByRegId(anyString());
		verify(uinDocumentDraftRepo, never()).deleteByRegId(anyString());
	}

	@Test
	public void should_notDeleteDraft_when_publishDraftV2_liveWriteFails_afterS3()
			throws IOException, IdRepoAppException {
		UinDraft draft = buildMinimalDraft();
		draft.setUin("1_YWJj");
		stubPublishDraftV2(draft);
		when(uinRepo.save(any())).thenThrow(JDBCConnectionException.class);

		IdRepoAppException thrown = assertThrows(IdRepoAppException.class,
				() -> idRepoServiceImpl.publishDraftV2("1234567890"));

		assertEquals(IdRepoErrorConstants.DATABASE_ACCESS_ERROR.getErrorCode(), thrown.getErrorCode());
		verify(objectStoreHelper).moveAllDraftBiometricsToLive(anyString(), anyString());
		verify(objectStoreHelper).moveAllDraftDemographicsToLive(anyString(), anyString());
		verify(uinDraftRepo, never()).deleteByRegId(anyString());
	}

	@Test
	public void should_keepLiveWrite_when_publishDraftV2_draftDeleteFails_afterS3AndCommit()
			throws IOException, IdRepoAppException {
		UinDraft draft = buildMinimalDraft();
		draft.setUin("1_YWJj");
		stubPublishDraftV2(draft);
		doThrow(JDBCConnectionException.class)
				.when(uinDraftRepo).deleteByRegId(anyString());

		IdRepoAppException thrown = assertThrows(IdRepoAppException.class,
				() -> idRepoServiceImpl.publishDraftV2("1234567890"));

		assertEquals(IdRepoErrorConstants.DATABASE_ACCESS_ERROR.getErrorCode(), thrown.getErrorCode());
		verify(objectStoreHelper).moveAllDraftBiometricsToLive(anyString(), anyString());
		verify(objectStoreHelper).moveAllDraftDemographicsToLive(anyString(), anyString());
		verify(uinRepo).save(any());
		verify(uinDraftRepo).deleteByRegId("1234567890");
	}

	@Test
	public void should_updateExistingLiveUin_and_notCreateSecondRow_when_publishDraftV2_retried()
			throws Exception {
		UinDraft draft = buildMinimalDraft();
		draft.setUin("1_YWJj");
		stubPublishDraftV2(draft);
		when(uinRepo.existsByUinHash(any())).thenReturn(true);
		Uin existing = new Uin();
		existing.setUinRefId("ref-id-123");
		existing.setStatusCode("ACTIVATED");
		existing.setUinData("{}".getBytes());
		IdRepoDraftServiceImpl spy = Mockito.spy(idRepoServiceImpl);
		doReturn(existing).when(spy).updateIdentity(any(), anyString());

		IdResponseDTO response = spy.publishDraftV2("1234567890");

		assertNotNull(response);
		assertEquals("ACTIVATED", response.getResponse().getStatus());
		assertNull(response.getMetadata());
		verify(spy).updateIdentity(any(), anyString());
		verify(vidDraftHelper, never()).generateDraftVid(any());
		verify(vidDraftHelper, never()).activateDraftVid(any());
		verify(objectStoreHelper).moveAllDraftBiometricsToLive(anyString(), anyString());
		verify(objectStoreHelper).moveAllDraftDemographicsToLive(anyString(), anyString());
		verify(uinDraftRepo).deleteByRegId("1234567890");
	}

	@Test
	public void should_addIdentity_when_publishDraftV2_generateDraftVidReturnsNull()
			throws Exception {
		UinDraft draft = buildMinimalDraft();
		draft.setUin("1_YWJj");
		stubPublishDraftV2(draft);
		when(uinRepo.existsByUinHash(any())).thenReturn(false);
		when(vidDraftHelper.generateDraftVid(any())).thenReturn(null);
		Uin saved = new Uin();
		saved.setUinRefId("ref-id-123");
		saved.setStatusCode("ACTIVATED");
		saved.setUinData("{}".getBytes());
		IdRepoDraftServiceImpl spy = Mockito.spy(idRepoServiceImpl);
		doReturn(saved).when(spy).addIdentity(any(), anyString());

		IdResponseDTO response = spy.publishDraftV2("1234567890");

		assertNotNull(response);
		assertEquals("ACTIVATED", response.getResponse().getStatus());
		assertNull(response.getMetadata());
		verify(spy).addIdentity(any(), anyString());
		verify(spy, never()).updateIdentity(any(), anyString());
		verify(vidDraftHelper).generateDraftVid(any());
		verify(vidDraftHelper).activateDraftVid(null);
	}

	@Test
	public void should_ignoreDuplicateLiveBioRows_when_publishDraftV2_retriedAfterPartialWrite()
			throws IOException, IdRepoAppException {
		UinDraft draft = buildMinimalDraft();
		draft.setUin("1_YWJj");
		stubPublishDraftV2(draft);
		when(uinBiometricRepo.saveAll(any())).thenThrow(new DataIntegrityViolationException("uk_uinb"));

		IdResponseDTO response = idRepoServiceImpl.publishDraftV2("1234567890");

		assertNotNull(response);
		assertEquals("ACTIVATED", response.getResponse().getStatus());
		verify(uinRepo).save(any());
		verify(uinBiometricRepo).saveAll(any());
		verify(uinDocumentRepo).saveAll(any());
		verify(uinDraftRepo).deleteByRegId("1234567890");
	}

	@Test
	public void should_ignoreDuplicateLiveDocRows_when_publishDraftV2_retriedAfterPartialWrite()
			throws IOException, IdRepoAppException {
		UinDraft draft = buildMinimalDraft();
		draft.setUin("1_YWJj");
		stubPublishDraftV2(draft);
		when(uinDocumentRepo.saveAll(any())).thenThrow(new DataIntegrityViolationException("uk_uind"));

		IdResponseDTO response = idRepoServiceImpl.publishDraftV2("1234567890");

		assertNotNull(response);
		assertEquals("ACTIVATED", response.getResponse().getStatus());
		verify(uinRepo).save(any());
		verify(uinBiometricRepo).saveAll(any());
		verify(uinDocumentRepo).saveAll(any());
		verify(uinDraftRepo).deleteByRegId("1234567890");
	}

	@Test
	public void should_extractBiometricsV2_skipExtraction_whenDraftBiometricsAreEmpty()
			throws IdRepoAppException, IOException {
		Map<String, String> formats = new HashMap<>();
		formats.put(FINGER_EXTRACTION_FORMAT, "fingerFormat");
		UinDraft draft = buildMinimalDraft();
		draft.setBiometrics(new ArrayList<>());
		when(uinDraftRepo.findByRegId(any())).thenReturn(Optional.of(draft));
		when(objectStoreHelper.getRidHash(anyString())).thenReturn("RID_HASH_TEST");

		IdResponseDTO response = idRepoServiceImpl.extractBiometricsV2("1234567890", formats);

		assertEquals("DRAFTED", response.getResponse().getStatus());
		verify(objectStoreHelper).getRidHash("1234567890");
		verify(objectStoreHelper, never()).deleteDraftBiometricObject(anyString(), anyString());
		verify(objectStoreHelper, never()).getDraftBiometricObject(anyString(), anyString());
	}

	@Test
	public void should_extractBiometricsV2_continue_when_deleteExistingDraftExtractionFails()
			throws IdRepoAppException, IOException {
		Map<String, String> formats = new HashMap<>();
		formats.put(FINGER_EXTRACTION_FORMAT, "fingerFormat");
		UinDraft draft = buildMinimalDraft();
		when(uinDraftRepo.findByRegId(any())).thenReturn(Optional.of(draft));
		when(objectStoreHelper.getRidHash(anyString())).thenReturn("RID_HASH_TEST");
		doThrow(new RuntimeException("stale-file-delete-failed"))
				.when(objectStoreHelper).deleteDraftBiometricObject(anyString(), anyString());

		IdResponseDTO response = idRepoServiceImpl.extractBiometricsV2("1234567890", formats);

		assertEquals("DRAFTED", response.getResponse().getStatus());
		verify(objectStoreHelper).deleteDraftBiometricObject("RID_HASH_TEST", "1234.finger.fingerFormat");
		verify(objectStoreHelper).getDraftBiometricObject("RID_HASH_TEST", "1234");
	}

	@Test
	public void should_storeAndReadBiometricsOnDraftRidHash_when_updateDraftV2() throws Exception {
		stubDocumentUpload();
		UinDraft draft = buildMinimalDraft();
		when(uinDraftRepo.findByRegId(anyString())).thenReturn(Optional.of(draft));
		when(objectStoreHelper.getRidHash(draft.getRegId())).thenReturn("AAFCC2383A50FAFD9131EF9F731CCCF276BBCD6D62076ADF6C887B791BB75D85");

		IdRequestDTO request = new IdRequestDTO();
		request.setRequest(documentUpdateRequest(draft.getUinData()));

		IdResponseDTO response = idRepoServiceImpl.updateDraftV2(draft.getRegId(), request);

		assertEquals("DRAFTED", response.getResponse().getStatus());
		verify(objectStoreHelper).putDraftBiometricObject(eq("AAFCC2383A50FAFD9131EF9F731CCCF276BBCD6D62076ADF6C887B791BB75D85"), any(), any());
		verify(objectStoreHelper).putDraftDemographicObject(eq("AAFCC2383A50FAFD9131EF9F731CCCF276BBCD6D62076ADF6C887B791BB75D85"), any(), any());
		verify(objectStoreHelper).getDraftBiometricObject(eq("AAFCC2383A50FAFD9131EF9F731CCCF276BBCD6D62076ADF6C887B791BB75D85"), eq("1234"));
		verify(objectStoreHelper, never()).putBiometricObject(any(), any(), any());
		verify(objectStoreHelper, never()).putDemographicObject(any(), any(), any());
		verify(objectStoreHelper, never()).getBiometricObject(any(), any());
	}

	@Test
	public void should_discardDraftV2_deleteObjectStoreFilesAndDbRecords_when_draftExists()
			throws IdRepoAppException {
		when(uinDraftRepo.existsByRegId(anyString())).thenReturn(true);
		when(objectStoreHelper.getRidHash(anyString())).thenReturn("RID_HASH_TEST");

		IdResponseDTO response = idRepoServiceImpl.discardDraftV2("1234567890");

		assertEquals("DISCARDED", response.getResponse().getStatus());
		assertNull(response.getResponse().getIdentity());
		assertNull(response.getResponse().getDocuments());
		verify(uinDraftRepo, never()).findByRegId(any());
		InOrder inOrder = inOrder(objectStoreHelper, uinBiometricDraftRepo, uinDocumentDraftRepo, uinDraftRepo);
		inOrder.verify(objectStoreHelper).deleteAllDraftBiometrics("RID_HASH_TEST");
		inOrder.verify(objectStoreHelper).deleteAllDraftDemographics("RID_HASH_TEST");
		inOrder.verify(uinBiometricDraftRepo).deleteByRegId("1234567890");
		inOrder.verify(uinDocumentDraftRepo).deleteByRegId("1234567890");
		inOrder.verify(uinDraftRepo).deleteByRegId("1234567890");
	}

	@Test
	public void should_discardDraftV2_keepDbRecords_when_objectDeleteFails()
			throws IdRepoAppException {
		when(uinDraftRepo.existsByRegId(anyString())).thenReturn(true);
		when(objectStoreHelper.getRidHash(anyString())).thenReturn("RID_HASH_TEST");
		doThrow(new IdRepoAppException(IdRepoErrorConstants.DRAFT_OBJECT_DELETE_FAILED.getErrorCode(),
				IdRepoErrorConstants.DRAFT_OBJECT_DELETE_FAILED.getErrorMessage()))
				.when(objectStoreHelper).deleteAllDraftBiometrics(anyString());

		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.discardDraftV2("1234567890"));
		assertEquals(IdRepoErrorConstants.DRAFT_OBJECT_DELETE_FAILED.getErrorCode(), thrown.getErrorCode());
		verify(objectStoreHelper, never()).deleteAllDraftDemographics(anyString());
		verify(uinDraftRepo, never()).deleteByRegId(anyString());
		verify(uinBiometricDraftRepo, never()).deleteByRegId(anyString());
		verify(uinDocumentDraftRepo, never()).deleteByRegId(anyString());
	}

	@Test
	public void should_throwNoRecordFound_when_discardDraftV2_ridDoesNotExist()
			throws IdRepoAppException {
		when(uinDraftRepo.existsByRegId(anyString())).thenReturn(false);

		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.discardDraftV2("1234567890"));

		assertEquals(IdRepoErrorConstants.NO_RECORD_FOUND.getErrorCode(), thrown.getErrorCode());
		verify(objectStoreHelper, never()).getRidHash(anyString());
		verify(objectStoreHelper, never()).deleteAllDraftBiometrics(anyString());
		verify(objectStoreHelper, never()).deleteAllDraftDemographics(anyString());
		verify(uinDraftRepo, never()).deleteByRegId(anyString());
	}

	@Test
	public void testDiscardDraftV2JDBCConnectionException() throws IdRepoAppException {
		when(uinDraftRepo.existsByRegId(any())).thenThrow(JDBCConnectionException.class);

		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.discardDraftV2("123567890"));

		assertEquals(IdRepoErrorConstants.DATABASE_ACCESS_ERROR.getErrorCode(), thrown.getErrorCode());
		verify(objectStoreHelper, never()).deleteAllDraftBiometrics(anyString());
	}

	@Test
	public void should_createDraftSuccessfully_when_ridDoesNotExist() throws IdRepoAppException {
		when(uinHistoryRepo.existsByRegId(any())).thenReturn(false);
		when(uinDraftRepo.existsByRegId(any())).thenReturn(false);
		IdResponseDTO response = idRepoServiceImpl.createDraftV2("REG123", null, false);
		assertDraftedResponse(response);
		UinDraft saved = captureSavedDraft();
		assertEquals("REG123", saved.getRegId());
		assertEquals("DRAFT", saved.getStatusCode());
		assertNull(saved.getUin());
		assertNull(saved.getUinHash());
		verify(idRepoServiceHelper, never()).generateUin();
		verify(objectStoreHelper, never()).copyBiometricLiveToDraft(any(), any(), any());
		verify(objectStoreHelper, never()).copyDemographicLiveToDraft(any(), any(), any());
		verify(uinDraftRepo, times(1)).save(any(UinDraft.class));
	}

	@Test
	public void should_throwRecordExists_when_ridAlreadyExists() {
		when(uinHistoryRepo.existsByRegId(any())).thenReturn(false);
		when(uinDraftRepo.existsByRegId(any())).thenReturn(true);
		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.createDraftV2("REG123", null, false));
		assertEquals(IdRepoErrorConstants.RECORD_EXISTS.getErrorCode(), thrown.getErrorCode());
		verify(uinDraftRepo, never()).save(any());
	}

	@Test
	public void should_throwRidOlderThanLatestProcessed_when_lostDraftRidExistsInHistoryButNotUin() {
		when(uinHistoryRepo.existsByRegId(any())).thenReturn(true);
		when(uinRepo.existsByRegId(any())).thenReturn(false);
		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.createDraftV2("REG123", null, false));
		assertEquals(IdRepoErrorConstants.RID_OLDER_THAN_LATEST_PROCESSED.getErrorCode(), thrown.getErrorCode());
		verify(uinDraftRepo, never()).save(any());
	}

	@Test
	public void should_createLostDraft_when_ridExistsInHistoryAndIsLatest() throws IdRepoAppException {
		when(uinHistoryRepo.existsByRegId(any())).thenReturn(true);
		when(uinRepo.existsByRegId(any())).thenReturn(true);
		when(uinDraftRepo.existsByRegId(any())).thenReturn(false);
		IdResponseDTO response = idRepoServiceImpl.createDraftV2("REG123", null, false);
		assertDraftedResponse(response);
		UinDraft saved = captureSavedDraft();
		assertEquals("REG123", saved.getRegId());
		assertEquals("DRAFT", saved.getStatusCode());
		assertNull(saved.getUin());
		assertNull(saved.getUinHash());
		verify(idRepoServiceHelper, never()).generateUin();
		verify(uinDraftRepo, times(1)).save(any(UinDraft.class));
	}

	@Test
	public void should_returnDemographicsOnly_when_typeIsDemographics() throws IdRepoAppException, IOException {
		UinDraft draft = buildMinimalDraft();
		when(uinDraftRepo.findByRegId(any())).thenReturn(Optional.of(draft));
		stubDraftObjectStoreReads();

		IdResponseDTO response = idRepoServiceImpl.getDraftV2("1234567890", new HashMap<>(), "demographics");

		assertEquals("DRAFTED", response.getResponse().getStatus());
		assertEquals(List.of("x", "y"), response.getResponse().getVerifiedAttributes());
		Map<String, Object> identity = mapper.convertValue(response.getResponse().getIdentity(),
				new TypeReference<Map<String, Object>>() {});
		assertEquals("2419762130", identity.get("UIN"));
		assertNull(identity.get("verifiedAttributes"));
		assertTrue(response.getResponse().getDocuments() == null
				|| response.getResponse().getDocuments().isEmpty());
		verify(objectStoreHelper).getRidHash("1234567890");
		verify(objectStoreHelper, never()).getDraftBiometricObject(anyString(), anyString());
		verify(objectStoreHelper, never()).getDraftDemographicObject(anyString(), anyString());
		verify(objectStoreHelper, never()).getBiometricObject(anyString(), anyString());
		verify(objectStoreHelper, never()).getDemographicObject(anyString(), anyString());
	}

	@Test
	public void should_throwInvalidInputParameter_when_typeIsInvalid() throws IdRepoAppException {
		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.getDraftV2("1234567890", new HashMap<>(), "invalid"));
		assertEquals(IdRepoErrorConstants.INVALID_INPUT_PARAMETER.getErrorCode(), thrown.getErrorCode());
		assertEquals(String.format(IdRepoErrorConstants.INVALID_INPUT_PARAMETER.getErrorMessage(), "type"),
				thrown.getErrorText());
		verify(uinDraftRepo, never()).findByRegId(any());
		verify(objectStoreHelper, never()).getRidHash(anyString());
	}

	@Test
	public void should_throwNoRecordFound_when_getDraftV2_ridDoesNotExist() throws IdRepoAppException {
		when(uinDraftRepo.findByRegId(any())).thenReturn(Optional.empty());
		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.getDraftV2("1234567890", new HashMap<>(), "demographics"));
		assertEquals(IdRepoErrorConstants.NO_RECORD_FOUND.getErrorCode(), thrown.getErrorCode());
		verify(objectStoreHelper, never()).getRidHash(anyString());
	}

	@Test
	public void should_createDraftWithUin_when_uinProvided_and_ridDoesNotExist() throws IdRepoAppException, IOException, NoSuchAlgorithmException {
		when(uinHistoryRepo.existsByRegId(any())).thenReturn(false);
		when(uinDraftRepo.existsByRegId(any())).thenReturn(false);
		Uin uinEntity = buildUinEntity();
		when(uinRepo.findWithBiometricsByUinHash(any())).thenReturn(Optional.of(uinEntity));
		stubCreateDraftCrypto();
		IdResponseDTO response = idRepoServiceImpl.createDraftV2("REG123", "274390482564", true);
		assertDraftedResponse(response);
		UinDraft saved = captureSavedDraft();
		assertEquals("REG123", saved.getRegId());
		assertEquals("DRAFT", saved.getStatusCode());
		assertEquals(uinEntity.getUinHash(), saved.getUinHash());
		assertEquals("1234_274390482564_YWJj", saved.getUin());
		verify(idRepoServiceHelper, never()).generateUin();
		verify(objectStoreHelper, never()).getRidHash(any());
		verify(objectStoreHelper, never()).copyBiometricLiveToDraft(any(), any(), any());
		verify(objectStoreHelper, never()).copyDemographicLiveToDraft(any(), any(), any());
		verify(proxyService, never()).retrieveIdentityByRid(any(), any(), any());
		verify(uinRepo).findWithBiometricsByUinHash(any());
		verify(uinDraftRepo, times(1)).save(any(UinDraft.class));
	}

	@Test
	public void should_createDraftWithGeneratedUin_when_uinIsNull_and_ridDoesNotExist() throws IdRepoAppException {
		when(uinHistoryRepo.existsByRegId(any())).thenReturn(false);
		when(uinDraftRepo.existsByRegId(any())).thenReturn(false);
		when(idRepoServiceHelper.generateUin()).thenReturn("274390482564");
		stubCreateDraftCrypto();
		when(securityManager.hash(any())).thenReturn("data-hash");
		IdResponseDTO response = idRepoServiceImpl.createDraftV2("REG123", null, true);
		assertDraftedResponse(response);
		UinDraft saved = captureSavedDraft();
		assertEquals("REG123", saved.getRegId());
		assertEquals("DRAFT", saved.getStatusCode());
		assertEquals("1234_274390482564_YWJj", saved.getUin());
		assertEquals("1234_some-hash", saved.getUinHash());
		assertEquals("data-hash", saved.getUinDataHash());
		assertNotNull(saved.getUinData());
		verify(idRepoServiceHelper, times(1)).generateUin();
		verify(objectStoreHelper, never()).getRidHash(any());
		verify(objectStoreHelper, never()).copyBiometricLiveToDraft(any(), any(), any());
		verify(objectStoreHelper, never()).copyDemographicLiveToDraft(any(), any(), any());
		verify(uinRepo, never()).findWithBiometricsByUinHash(any());
		verify(uinRepo, never()).findWithBiometricsByRegId(any());
		verify(uinDraftRepo, times(1)).save(any(UinDraft.class));
	}

	@Test
	public void should_throwRecordExists_when_createDraftWithUin_ridAlreadyExists() throws IdRepoAppException {
		when(uinHistoryRepo.existsByRegId(any())).thenReturn(false);
		when(uinDraftRepo.existsByRegId(any())).thenReturn(true);
		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.createDraftV2("REG123", "274390482564", true));
		assertEquals(IdRepoErrorConstants.RECORD_EXISTS.getErrorCode(), thrown.getErrorCode());
		verify(uinDraftRepo, never()).save(any());
		verify(idRepoServiceHelper, never()).generateUin();
	}

	@Test
	public void should_throwNoRecordFound_when_createDraftWithUin_uinNotInDb() throws IdRepoAppException {
		when(uinHistoryRepo.existsByRegId(any())).thenReturn(false);
		when(uinDraftRepo.existsByRegId(any())).thenReturn(false);
		when(securityManager.getSaltKeyForId(anyString())).thenReturn(1234);
		when(uinHashSaltRepo.retrieveSaltById(anyInt())).thenReturn("hashSalt");
		when(securityManager.hashwithSalt(any(), any())).thenReturn("some-hash");
		when(uinRepo.findWithBiometricsByUinHash(any())).thenReturn(Optional.empty());
		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.createDraftV2("REG123", "274390482564", true));
		assertEquals(IdRepoErrorConstants.NO_RECORD_FOUND.getErrorCode(), thrown.getErrorCode());
		verify(uinDraftRepo, never()).save(any());
		verify(idRepoServiceHelper, never()).generateUin();
	}

	@Test
	public void should_throwDatabaseAccessError_when_createDraftWithUin_jdbcException() {
		when(uinDraftRepo.existsByRegId(any())).thenThrow(JDBCConnectionException.class);
		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.createDraftV2("REG123", "274390482564", true));
		assertEquals(IdRepoErrorConstants.DATABASE_ACCESS_ERROR.getErrorCode(), thrown.getErrorCode());
		verify(uinDraftRepo, never()).save(any());
	}

	@Test
	public void should_reuseExistingUin_when_uinIsNull_and_ridAlreadyCommitted() throws Exception {
		// Reprocess of a previously committed NEW packet: uin=null but uin_h has an entry.
		when(uinDraftRepo.existsByRegId(any())).thenReturn(false);
		when(uinHistoryRepo.existsByRegId(any())).thenReturn(true);
		// This RID is still the latest/current one on the live Uin table (not superseded).
		when(uinRepo.existsByRegId(any())).thenReturn(true);

		Uin uinEntity = buildUinEntity();
		uinEntity.setUin("1234_YWJj");
		uinEntity.setUinHash("1234_some-hash");
		when(uinRepo.findWithBiometricsByRegId("REG123")).thenReturn(Optional.of(uinEntity));
		when(securityManager.decryptWithSalt(any(), any(), any())).thenReturn("274390482564".getBytes());
		when(securityManager.getSaltKeyForId(anyString())).thenReturn(1234);
		when(uinEncryptSaltRepo.retrieveSaltById(anyInt())).thenReturn("YWJj");
		when(securityManager.encryptWithSalt(any(), any(), any())).thenReturn("encrypted".getBytes());
		when(uinHashSaltRepo.retrieveSaltById(anyInt())).thenReturn("hashSalt");
		when(securityManager.hashwithSalt(any(), any())).thenReturn(uinEntity.getUinHash().split("_", 2)[1]);

		IdResponseDTO response = idRepoServiceImpl.createDraftV2("REG123", null, true);

		assertDraftedResponse(response);
		UinDraft saved = captureSavedDraft();
		assertEquals("REG123", saved.getRegId());
		assertEquals("DRAFT", saved.getStatusCode());
		assertEquals(uinEntity.getUinHash(), saved.getUinHash());
		assertEquals("1234_274390482564_YWJj", saved.getUin());
		verify(idRepoServiceHelper, never()).generateUin();
		verify(proxyService, never()).retrieveIdentityByRid(any(), any(), any());
		verify(uinRepo).findWithBiometricsByRegId("REG123");
		verify(uinRepo, never()).findByUinHash(any());
		verify(uinRepo, never()).findWithBiometricsByUinHash(any());
		verify(objectStoreHelper, never()).getRidHash(any());
		verify(uinDraftRepo, times(1)).save(any(UinDraft.class));
	}

	@Test
	public void should_updateUinOnDraft_when_ridExists() throws IdRepoAppException, IOException {
		UinDraft draft = buildMinimalDraft();
		// getUinHash("274390482564") resolves to "1234_some-hash" under the stubs below —
		// align the draft's stored hash so the "restamp with different UIN" guard doesn't trip.
		draft.setUinHash("1234_some-hash");
		when(uinDraftRepo.findByRegId(anyString())).thenReturn(Optional.of(draft));
		when(uinRepo.existsByUinHash(any())).thenReturn(true);
		when(uinRepo.findByUinHash(any())).thenReturn(Optional.of(buildLiveUin()));
		when(securityManager.getSaltKeyForId(anyString())).thenReturn(1234);
		when(uinEncryptSaltRepo.retrieveSaltById(anyInt())).thenReturn("YWJj");
		when(securityManager.encryptWithSalt(any(), any(), any())).thenReturn("encrypted".getBytes());
		when(uinHashSaltRepo.retrieveSaltById(anyInt())).thenReturn("hashSalt");
		when(securityManager.hashwithSalt(any(), any())).thenReturn("some-hash");
		IdResponseDTO response = idRepoServiceImpl.updateDraftUinData("REG123", "274390482564");
		assertNotNull(response);
		assertEquals("DRAFTED", response.getResponse().getStatus());
		assertEquals("1234_some-hash", draft.getUinHash());
		assertEquals("1234_encrypted", draft.getUin());
		verify(uinDraftRepo).flush();
		verify(uinDraftRepo, never()).save(any());
	}

	@Test
	public void should_updateDraftV2_successfully() throws IdRepoAppException, IOException {
		UinDraft draft = buildMinimalDraft();
		when(uinDraftRepo.findByRegId(any())).thenReturn(Optional.of(draft));
		IdRequestDTO request = new IdRequestDTO();
		request.setRequest(new RequestDTO());
		IdResponseDTO response = idRepoServiceImpl.updateDraftV2("1234567890", request);
		assertEquals("DRAFTED", response.getResponse().getStatus());
		assertNull(response.getResponse().getIdentity());
		assertNull(response.getResponse().getDocuments());
		verify(uinDraftRepo).save(draft);
		verify(objectStoreHelper, never()).getRidHash(anyString());
	}

	@Test
	public void should_throwDraftUinDetailsNotFound_when_publishDraftV2_uinIsNull()
			throws IOException, IdRepoAppException {
		ReflectionTestUtils.setField(idRepoServiceImpl, "anonymousProfileHelper", anonymousProfileHelper);
		UinDraft draft = buildMinimalDraft();
		draft.setUin(null);
		when(uinDraftRepo.findByRegId(any())).thenReturn(Optional.of(draft));
		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.publishDraftV2("1234567890"));
		assertEquals(IdRepoErrorConstants.DRAFT_UIN_DETAILS_NOT_FOUND.getErrorCode(), thrown.getErrorCode());
		verify(objectStoreHelper, never()).moveAllDraftBiometricsToLive(anyString(), anyString());
		verify(objectStoreHelper, never()).moveAllDraftDemographicsToLive(anyString(), anyString());
	}

	@Test
	public void should_returnEmptyResponse_when_extractBiometricsV2_extractionFormatsEmpty() throws IdRepoAppException {
		IdResponseDTO response = idRepoServiceImpl.extractBiometricsV2("1234567890", new HashMap<>());
		assertEquals("DRAFTED", response.getResponse().getStatus());
		assertNull(response.getResponse().getIdentity());
		assertNull(response.getResponse().getDocuments());
		verify(uinDraftRepo, never()).findByRegId(any());
		verify(objectStoreHelper, never()).getRidHash(anyString());
	}

	@Test
	public void should_throwNoRecordFound_when_extractBiometricsV2_ridDoesNotExist()
			throws IdRepoAppException {
		Map<String, String> formats = new HashMap<>();
		formats.put(FINGER_EXTRACTION_FORMAT, "fingerFormat");
		when(uinDraftRepo.findByRegId(any())).thenReturn(Optional.empty());
		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.extractBiometricsV2("REG123", formats));
		assertEquals(IdRepoErrorConstants.NO_RECORD_FOUND.getErrorCode(), thrown.getErrorCode());
		verify(objectStoreHelper, never()).getRidHash(anyString());
	}

	@Test
	public void should_throwDatabaseAccessError_when_extractBiometricsV2_jdbcException()
			throws IdRepoAppException {
		Map<String, String> formats = new HashMap<>();
		formats.put(FINGER_EXTRACTION_FORMAT, "fingerFormat");
		when(uinDraftRepo.findByRegId(any())).thenThrow(JDBCConnectionException.class);
		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				idRepoServiceImpl.extractBiometricsV2("REG123", formats));
		assertEquals(IdRepoErrorConstants.DATABASE_ACCESS_ERROR.getErrorCode(), thrown.getErrorCode());
		verify(objectStoreHelper, never()).getRidHash(anyString());
	}

	@Test
	public void should_publishDraftV2_moveBiometricAndDemographic_with_ridHashSrc_and_uinHashDest()
			throws IdRepoAppException, IOException {
		UinDraft draft = buildMinimalDraft();
		draft.setUin("1_YWJj");
		stubPublishDraftV2(draft);

		IdResponseDTO response = idRepoServiceImpl.publishDraftV2("1234567890");

		assertNotNull(response);
		assertEquals("ACTIVATED", response.getResponse().getStatus());
		assertEquals(Map.of("vid", "VID-1"), response.getMetadata());
		String expectedDest = "5B72C3B57A72C6497461289FCA7B1F865ED6FB0596B446FEA1F92AF931A5D4B7";
		InOrder inOrder = inOrder(objectStoreHelper, uinRepo, uinBiometricDraftRepo, uinDocumentDraftRepo, uinDraftRepo);
		inOrder.verify(objectStoreHelper).moveAllDraftBiometricsToLive("RID_HASH_TEST", expectedDest);
		inOrder.verify(objectStoreHelper).moveAllDraftDemographicsToLive("RID_HASH_TEST", expectedDest);
		inOrder.verify(uinRepo).save(any());
		inOrder.verify(uinBiometricDraftRepo).deleteByRegId("1234567890");
		inOrder.verify(uinDocumentDraftRepo).deleteByRegId("1234567890");
		inOrder.verify(uinDraftRepo).deleteByRegId("1234567890");
		verify(vidDraftHelper).generateDraftVid(any());
		verify(vidDraftHelper).activateDraftVid(any());
	}

	@Test
	public void should_publishDraftV2_moveFiles_before_deleteDbRecords()
			throws IdRepoAppException, IOException {
		UinDraft draft = buildMinimalDraft();
		draft.setUin("1_YWJj");
		stubPublishDraftV2(draft);

		idRepoServiceImpl.publishDraftV2("1234567890");

		// Files must move BEFORE live write and BEFORE draft DB delete.
		InOrder inOrder = inOrder(objectStoreHelper, uinBiometricDraftRepo, uinDocumentDraftRepo, uinDraftRepo);
		inOrder.verify(objectStoreHelper).moveAllDraftBiometricsToLive(anyString(), anyString());
		inOrder.verify(objectStoreHelper).moveAllDraftDemographicsToLive(anyString(), anyString());
		inOrder.verify(uinBiometricDraftRepo).deleteByRegId("1234567890");
		inOrder.verify(uinDocumentDraftRepo).deleteByRegId("1234567890");
		inOrder.verify(uinDraftRepo).deleteByRegId("1234567890");
	}

	@Test
	public void should_extractBiometricsV2_readFromDraftPath_using_ridHash()
			throws IdRepoAppException, IOException {
		Map<String, String> formats = new HashMap<>();
		formats.put(FINGER_EXTRACTION_FORMAT, "fingerFormat");
		UinDraft draft = buildMinimalDraft();
		when(uinDraftRepo.findByRegId(any())).thenReturn(Optional.of(draft));
		when(objectStoreHelper.getRidHash(anyString())).thenReturn("RID_HASH_TEST");

		IdResponseDTO response = idRepoServiceImpl.extractBiometricsV2("1234567890", formats);

		assertEquals("DRAFTED", response.getResponse().getStatus());
		assertNull(response.getResponse().getIdentity());
		assertNull(response.getResponse().getDocuments());
		verify(objectStoreHelper).getDraftBiometricObject("RID_HASH_TEST", "1234");
		verify(objectStoreHelper, never()).getBiometricObject(anyString(), anyString());
		verify(objectStoreHelper, never()).deleteBiometricObject(anyString(), anyString());
	}

	private void stubPublishDraftV2(UinDraft draft) throws IdRepoAppException {
		when(uinDraftRepo.findByRegId(any())).thenReturn(Optional.of(draft));
		when(securityManager.decryptWithSalt(any(), any(), any())).thenReturn("274390482564".getBytes());
		when(securityManager.getSaltKeyForId(anyString())).thenReturn(123);
		when(uinHashSaltRepo.retrieveSaltById(anyInt())).thenReturn("hashSalt");
		when(securityManager.hashwithSalt(any(), any()))
				.thenReturn("5B72C3B57A72C6497461289FCA7B1F865ED6FB0596B446FEA1F92AF931A5D4B7");
		ReflectionTestUtils.setField(idRepoServiceImpl, "activeStatus", "ACTIVATED");
		when(uinEncryptSaltRepo.retrieveSaltById(anyInt())).thenReturn("dGVzdA==");
		when(securityManager.hash(any())).thenReturn("DATAHASH");
		Uin savedUin = new Uin();
		savedUin.setUinRefId("ref-id-123");
		savedUin.setUin("encrypted-uin");
		savedUin.setUinData("{}".getBytes());
		savedUin.setStatusCode("ACTIVATED");
		when(uinRepo.save(any())).thenReturn(savedUin);
		when(securityManager.getIdHashWithSaltModuloByPlainIdHash(anyString(), any())).thenReturn("IDHASH");
		when(anonymousProfileHelper.setRegId(anyString())).thenReturn(anonymousProfileHelper);
		when(objectStoreHelper.getRidHash(anyString())).thenReturn("RID_HASH_TEST");
		when(vidDraftHelper.generateDraftVid(any())).thenReturn("VID-1");
	}

	private UinDraft lostDraftWithUinData(Map<String, Object> identity) {
		UinDraft draft = new UinDraft();
		draft.setRegId("1234567890");
		draft.setStatusCode("DRAFT");
		draft.setUin(null);
		draft.setUinHash(null);
		draft.setUinData(convertIdentity(identity));
		draft.setBiometrics(new ArrayList<>());
		draft.setDocuments(new ArrayList<>());
		return draft;
	}

	private IdRequestDTO identityUpdateRequest(Map<String, Object> identity) {
		IdRequestDTO request = new IdRequestDTO();
		RequestDTO req = new RequestDTO();
		req.setRegistrationId("1234567890");
		req.setIdentity(new HashMap<>(identity));
		request.setRequest(req);
		return request;
	}

	private byte[] convertIdentity(Map<String, Object> identity) {
		try {
			return mapper.writeValueAsBytes(identity);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException(e);
		}
	}

	private void stubDocumentUpload() throws Exception {
		when(cbeffUtil.validateXML(any())).thenReturn(true);
		when(securityManager.hash(any()))
				.thenReturn("A2C07E94066BE52308E96ABAD995035E62985A1B0D8837E9ACAB47F8F8A52014");
		when(identityUpdateTracker.findById(any())).thenReturn(Optional.empty());
	}

	private RequestDTO documentUpdateRequest(byte[] identityBytes) throws IOException {
		RequestDTO req = new RequestDTO();
		req.setIdentity(mapper.readValue(identityBytes, Object.class));
		DocumentsDTO bio = new DocumentsDTO();
		bio.setCategory("individualBiometrics");
		bio.setValue(Base64.getEncoder().encodeToString("text biomterics".getBytes()));
		DocumentsDTO demo = new DocumentsDTO();
		demo.setCategory("proofOfIdentity");
		demo.setValue(Base64.getEncoder().encodeToString("pdf-bytes".getBytes()));
		req.setDocuments(List.of(bio, demo));
		return req;
	}

	private UinDraft captureSavedDraft() {
		ArgumentCaptor<UinDraft> captor = ArgumentCaptor.forClass(UinDraft.class);
		verify(uinDraftRepo).save(captor.capture());
		return captor.getValue();
	}

	private void assertDraftedResponse(IdResponseDTO response) {
		assertNotNull(response);
		assertNotNull(response.getResponse());
		assertEquals("DRAFTED", response.getResponse().getStatus());
		assertNull(response.getResponse().getIdentity());
		assertNull(response.getResponse().getDocuments());
	}

	private void stubDraftObjectStoreReads() throws IdRepoAppException {
		when(objectStoreHelper.getRidHash(anyString())).thenReturn("RID_HASH_TEST");
		when(objectStoreHelper.getDraftBiometricObject(eq("RID_HASH_TEST"), eq("1234")))
				.thenReturn("cbeff-bytes".getBytes());
		when(proxyService.getBiometricsForRequestedFormatsDraft(any(), any(), any(), any()))
				.thenReturn("extracted-cbeff".getBytes());
		when(objectStoreHelper.getDraftDemographicObject(eq("RID_HASH_TEST"), eq("1236")))
				.thenReturn("doc-bytes".getBytes());
	}

	private void stubCreateDraftCrypto() throws IdRepoAppException {
		when(securityManager.getSaltKeyForId(anyString())).thenReturn(1234);
		when(uinEncryptSaltRepo.retrieveSaltById(anyInt())).thenReturn("YWJj");
		when(securityManager.encryptWithSalt(any(), any(), any())).thenReturn("encrypted".getBytes());
		when(uinHashSaltRepo.retrieveSaltById(anyInt())).thenReturn("hashSalt");
		when(securityManager.hashwithSalt(any(), any())).thenReturn("some-hash");
	}

	private Uin buildUinEntity() throws IOException, NoSuchAlgorithmException {
		Uin uinEntity = new Uin();
		String uinHash = HexFormat.of().withUpperCase().formatHex(MessageDigest.getInstance("SHA-256").digest("274390482564".getBytes()));
		uinEntity.setUinHash("123_" + uinHash);
		uinEntity.setUin("274390482564");
		uinEntity.setUinData("274390482564".getBytes());
		uinEntity.setUinDataHash(uinHash);
		uinEntity.setStatusCode("ACTIVATED");
		uinEntity.setBiometrics(new ArrayList<>());
		uinEntity.setDocuments(new ArrayList<>());
		return uinEntity;
	}

	private UinDraft buildMinimalDraft() throws IOException {
		UinDraft uin = new UinDraft();
		uin.setUin("274390482564");
		uin.setUinHash("123_5B72C3B57A72C6497461289FCA7B1F865ED6FB0596B446FEA1F92AF931A5D4B7");
		uin.setRegId("1234567890");
		String identityData = IOUtils.toString(
				this.getClass().getClassLoader().getResourceAsStream("identity-data.json"), StandardCharsets.UTF_8);
		uin.setUinData(identityData.getBytes());
		uin.setStatusCode("DRAFTED");
		UinBiometricDraft biometric = new UinBiometricDraft();
		biometric.setBiometricFileType("individualBiometrics");
		biometric.setBiometricFileHash("A2C07E94066BE52308E96ABAD995035E62985A1B0D8837E9ACAB47F8F8A52014");
		biometric.setBioFileId("1234");
		biometric.setBiometricFileName("name");
		uin.setBiometrics(new ArrayList<>(List.of(biometric)));
		UinDocumentDraft document = new UinDocumentDraft();
		document.setDoccatCode("ProofOfIdentity");
		document.setDocHash("3A6EB0790F39AC87C94F3856B2DD2C5D110E6811602261A9A923D3BB23ADC8B7");
		document.setDocId("1236");
		document.setDocName("name");
		uin.setDocuments(new ArrayList<>(List.of(document)));
		return uin;
	}

	private Uin buildLiveUin() throws IOException {
		Uin uin = new Uin();
		String identityData = IOUtils.toString(
				this.getClass().getClassLoader().getResourceAsStream("identity-data.json"), StandardCharsets.UTF_8);
		uin.setUinData(identityData.getBytes());
		return uin;
	}
}
