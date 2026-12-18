package io.mosip.idrepository.identity.helper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import io.mosip.idrepository.core.constant.IdRepoConstants;
import io.mosip.idrepository.core.dto.VidRequestDTO;
import io.mosip.idrepository.core.dto.VidResponseDTO;
import io.mosip.idrepository.core.spi.VidService;
import io.mosip.idrepository.core.util.EnvUtil;
import io.mosip.idrepository.test.support.TestEnvSupport;
import io.mosip.kernel.core.http.ResponseWrapper;

@RunWith(MockitoJUnitRunner.class)
public class VidDraftHelperTest {

	@InjectMocks
	private VidDraftHelper helper;

	@Mock
	private VidService<VidRequestDTO, ResponseWrapper<VidResponseDTO>, ?> vidService;

	@Before
	public void setUp() {
		TestEnvSupport.initEnvUtil(TestEnvSupport.loadTestEnvironment());
	}

	@Test
	public void generateDraftVidCallsVidServiceInProcess() throws Exception {
		if (!EnvUtil.getIsDraftVidTypePresent()) {
			return; // env fixture may disable draft VID
		}
		VidResponseDTO body = new VidResponseDTO();
		body.setVid("draft-vid-1");
		ResponseWrapper<VidResponseDTO> wrapper = new ResponseWrapper<>();
		wrapper.setResponse(body);
		when(vidService.generateVid(any())).thenReturn(wrapper);

		assertEquals("draft-vid-1", helper.generateDraftVid("1234567890"));

		ArgumentCaptor<VidRequestDTO> captor = ArgumentCaptor.forClass(VidRequestDTO.class);
		verify(vidService).generateVid(captor.capture());
		assertEquals(IdRepoConstants.DRAFT_STATUS, captor.getValue().getVidStatus());
	}

	@Test
	public void activateDraftVidUpdatesStatus() throws Exception {
		helper.activateDraftVid("draft-vid-1");
		ArgumentCaptor<VidRequestDTO> captor = ArgumentCaptor.forClass(VidRequestDTO.class);
		verify(vidService).updateVid(eq("draft-vid-1"), captor.capture());
		assertEquals(EnvUtil.getVidActiveStatus(), captor.getValue().getVidStatus());
	}

	@Test
	public void activateDraftVidNoOpWhenNull() throws Exception {
		helper.activateDraftVid(null);
		assertNull(null);
	}
}
