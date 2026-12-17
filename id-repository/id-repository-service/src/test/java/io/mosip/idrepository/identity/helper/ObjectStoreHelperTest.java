package io.mosip.idrepository.identity.helper;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.test.util.ReflectionTestUtils;

import com.amazonaws.services.s3.model.AmazonS3Exception;

import io.mosip.commons.khazana.dto.ObjectStoreReference;
import io.mosip.commons.khazana.exception.ObjectStoreAdapterException;
import io.mosip.commons.khazana.spi.ObjectStoreAdapter;
import io.mosip.idrepository.core.constant.IdRepoErrorConstants;
import io.mosip.idrepository.core.exception.IdRepoAppException;
import io.mosip.idrepository.core.security.IdRepoSecurityManager;

@RunWith(MockitoJUnitRunner.class)
public class ObjectStoreHelperTest {

	@InjectMocks
	private ObjectStoreHelper helper;

	@Mock
	private ObjectStoreAdapter objectStore;

	@Mock
	private IdRepoSecurityManager securityManager;

	@Before
	public void setUp() {
		ReflectionTestUtils.setField(helper, "bioDataRefId", "biometric_data");
		ReflectionTestUtils.setField(helper, "demoDataRefId", "demographic_data");
		ReflectionTestUtils.setField(helper, "objectStoreAccountName", "idrepo");
		ReflectionTestUtils.setField(helper, "objectStoreBucketName", "idrepo");
		ReflectionTestUtils.setField(helper, "objectStore", objectStore);
	}

	@Test
	public void getDemographicObjectSkipsExistsCheck() throws Exception {
		byte[] cipher = "cipher".getBytes();
		byte[] plain = "plain".getBytes();
		when(objectStore.getObject(eq("idrepo"), eq("idrepo"), any(), any(), eq("hash/Demographics/doc1")))
				.thenReturn(new ByteArrayInputStream(cipher));
		when(securityManager.decrypt(cipher, "demographic_data")).thenReturn(plain);

		assertArrayEquals(plain, helper.getDemographicObject("hash", "doc1"));
		verify(objectStore, never()).exists(any(), any(), any(), any(), any());
	}

	@Test
	public void getBiometricObjectMapsMissingKeyToFileNotFound() throws Exception {
		AmazonS3Exception missing = new AmazonS3Exception("Not Found");
		missing.setStatusCode(404);
		missing.setErrorCode("NoSuchKey");
		when(objectStore.getObject(any(), any(), any(), any(), any())).thenThrow(missing);

		try {
			helper.getBiometricObject("hash", "bio1");
			fail("expected FILE_NOT_FOUND");
		} catch (IdRepoAppException e) {
			assertEquals(IdRepoErrorConstants.FILE_NOT_FOUND.getErrorCode(), e.getErrorCode());
		}
	}

	@Test
	public void testCopyBiometricLiveToDraft_Success() throws IdRepoAppException {
		when(objectStore.moveObject(any(), any(), anyBoolean())).thenReturn(Boolean.TRUE);
		helper.copyBiometricLiveToDraft("liveHash", "ridHash", "fileRefId");
		ArgumentCaptor<ObjectStoreReference> srcCaptor = ArgumentCaptor.forClass(ObjectStoreReference.class);
		ArgumentCaptor<ObjectStoreReference> dstCaptor = ArgumentCaptor.forClass(ObjectStoreReference.class);
		verify(objectStore).moveObject(srcCaptor.capture(), dstCaptor.capture(), eq(false));
		assertEquals("liveHash/Biometrics/fileRefId", srcCaptor.getValue().getObjectName());
		assertEquals("_draft/ridHash/Biometrics/fileRefId", dstCaptor.getValue().getObjectName());
	}

	@Test
	public void testCopyBiometricLiveToDraft_Exception() {
		when(objectStore.moveObject(any(), any(), anyBoolean()))
				.thenThrow(new ObjectStoreAdapterException("ERR", "copy failed"));
		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				helper.copyBiometricLiveToDraft("liveHash", "ridHash", "fileRefId"));
		assertEquals(IdRepoErrorConstants.DRAFT_OBJECT_COPY_FAILED.getErrorCode(), thrown.getErrorCode());
		assertEquals(String.format(IdRepoErrorConstants.DRAFT_OBJECT_COPY_FAILED.getErrorMessage(),
				"object copy"),
				thrown.getErrorText());
	}

	@Test
	public void testCopyBiometricLiveToDraft_ReturnsFalse_ThrowsDraftObjectCopyFailed() {
		when(objectStore.moveObject(any(), any(), anyBoolean())).thenReturn(Boolean.FALSE);
		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				helper.copyBiometricLiveToDraft("liveHash", "ridHash", "fileRefId"));
		assertEquals(IdRepoErrorConstants.DRAFT_OBJECT_COPY_FAILED.getErrorCode(), thrown.getErrorCode());
		assertEquals(String.format(IdRepoErrorConstants.DRAFT_OBJECT_COPY_FAILED.getErrorMessage(),
				"copy not supported by adapter"),
				thrown.getErrorText());
	}

	@Test
	public void testCopyDemographicLiveToDraft_Success() throws IdRepoAppException {
		when(objectStore.moveObject(any(), any(), anyBoolean())).thenReturn(Boolean.TRUE);
		helper.copyDemographicLiveToDraft("liveHash", "ridHash", "fileRefId");
		ArgumentCaptor<ObjectStoreReference> srcCaptor = ArgumentCaptor.forClass(ObjectStoreReference.class);
		ArgumentCaptor<ObjectStoreReference> dstCaptor = ArgumentCaptor.forClass(ObjectStoreReference.class);
		verify(objectStore).moveObject(srcCaptor.capture(), dstCaptor.capture(), eq(false));
		assertEquals("liveHash/Demographics/fileRefId", srcCaptor.getValue().getObjectName());
		assertEquals("_draft/ridHash/Demographics/fileRefId", dstCaptor.getValue().getObjectName());
	}

	@Test
	public void testCopyDemographicLiveToDraft_Exception() {
		when(objectStore.moveObject(any(), any(), anyBoolean()))
				.thenThrow(new ObjectStoreAdapterException("ERR", "copy failed"));
		IdRepoAppException thrown = assertThrows(IdRepoAppException.class, () ->
				helper.copyDemographicLiveToDraft("liveHash", "ridHash", "fileRefId"));
		assertEquals(IdRepoErrorConstants.DRAFT_OBJECT_COPY_FAILED.getErrorCode(), thrown.getErrorCode());
		assertEquals(String.format(IdRepoErrorConstants.DRAFT_OBJECT_COPY_FAILED.getErrorMessage(),
				"object copy"),
				thrown.getErrorText());
	}
}
