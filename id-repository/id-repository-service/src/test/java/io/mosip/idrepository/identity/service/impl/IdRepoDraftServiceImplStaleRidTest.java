package io.mosip.idrepository.identity.service.impl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import io.mosip.idrepository.core.constant.IdRepoErrorConstants;
import io.mosip.idrepository.core.exception.IdRepoAppException;
import io.mosip.idrepository.core.security.IdRepoSecurityManager;
import io.mosip.idrepository.identity.repository.UinDraftRepo;
import io.mosip.idrepository.core.repository.UinHashSaltRepo;
import io.mosip.idrepository.identity.repository.UinHistoryRepo;
import io.mosip.idrepository.identity.repository.UinRepo;

/**
 * Stale RID guard in {@code createDraftV2}. Each publish moves {@code uin.reg_id} to the published
 * RID and records it in {@code uin_h}, so a RID found in history but not in the UIN table has been
 * superseded. Reprocessing it must fail with {@code RID_OLDER_THAN_LATEST_PROCESSED}, including
 * an UPDATE packet that is reprocessed with its UIN (DSL Scenario 13).
 */
@RunWith(MockitoJUnitRunner.Silent.class)
public class IdRepoDraftServiceImplStaleRidTest {

	private static final String OLDER_RID = "11432113871275020261211053340";

	private static final String UIN = "7493140816";

	@InjectMocks
	private IdRepoDraftServiceImpl draftService;

	@Mock
	private UinDraftRepo uinDraftRepo;

	@Mock
	private UinHistoryRepo uinHistoryRepo;

	@Mock
	private UinRepo uinRepo;

	@Mock
	private UinHashSaltRepo uinHashSaltRepo;

	@Mock
	private IdRepoSecurityManager securityManager;

	@Mock
	private TransactionTemplate transactionTemplate;

	@Before
	@SuppressWarnings("unchecked")
	public void before() {
		when(transactionTemplate.execute(any())).thenAnswer(
				invocation -> ((TransactionCallback<Object>) invocation.getArgument(0)).doInTransaction(null));
		when(uinDraftRepo.existsByRegId(OLDER_RID)).thenReturn(false);
		when(securityManager.getSaltKeyForId(UIN)).thenReturn(1);
		when(uinHashSaltRepo.retrieveSaltById(anyInt())).thenReturn("salt");
		when(securityManager.hashwithSalt(any(), any())).thenReturn("hash");
		// No live identity for the UIN: a request that gets past the stale check stops here.
		when(uinRepo.findWithBiometricsByUinHash(any())).thenReturn(Optional.empty());
	}

	/** Scenario 13: an older UPDATE reprocessed with its UIN after a newer UPDATE is rejected. */
	@Test
	public void supersededUpdateWithUinIsRejected() {
		processedBefore(true, false);
		assertErrorCode(IdRepoErrorConstants.RID_OLDER_THAN_LATEST_PROCESSED, UIN, false);
	}

	/** A superseded packet reprocessed without a UIN (NEW reprocess) is still rejected. */
	@Test
	public void supersededReprocessWithoutUinIsRejected() {
		processedBefore(true, false);
		assertErrorCode(IdRepoErrorConstants.RID_OLDER_THAN_LATEST_PROCESSED, null, true);
	}

	/** Reprocessing the latest UPDATE with its UIN passes the stale check (Scenario 12). */
	@Test
	public void latestUpdateWithUinPassesStaleCheck() {
		processedBefore(true, true);
		assertErrorCode(IdRepoErrorConstants.NO_RECORD_FOUND, UIN, false);
	}

	/** A first-time UPDATE that was never processed passes the stale check. */
	@Test
	public void newUpdateWithUinPassesStaleCheck() {
		processedBefore(false, false);
		assertErrorCode(IdRepoErrorConstants.NO_RECORD_FOUND, UIN, false);
	}

	private void processedBefore(boolean inHistory, boolean isLiveRid) {
		when(uinHistoryRepo.existsByRegId(OLDER_RID)).thenReturn(inHistory);
		when(uinRepo.existsByRegId(OLDER_RID)).thenReturn(isLiveRid);
	}

	private void assertErrorCode(IdRepoErrorConstants expected, String uin, boolean generateUin) {
		try {
			draftService.createDraftV2(OLDER_RID, uin, generateUin);
			fail("expected " + expected.getErrorCode());
		} catch (IdRepoAppException e) {
			assertEquals(expected.getErrorCode(), e.getErrorCode());
		}
		verify(uinDraftRepo, never()).save(any());
	}
}
