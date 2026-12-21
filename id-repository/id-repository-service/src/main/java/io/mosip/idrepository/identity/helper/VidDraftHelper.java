package io.mosip.idrepository.identity.helper;

import static io.mosip.idrepository.core.constant.IdRepoConstants.DRAFT_STATUS;
import static io.mosip.idrepository.core.constant.IdRepoErrorConstants.VID_GENERATION_FAILED;

import java.util.Objects;

import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import io.mosip.idrepository.core.dto.VidRequestDTO;
import io.mosip.idrepository.core.dto.VidResponseDTO;
import io.mosip.idrepository.core.exception.IdRepoAppException;
import io.mosip.idrepository.core.logger.IdRepoLogger;
import io.mosip.idrepository.core.security.IdRepoSecurityManager;
import io.mosip.idrepository.core.spi.VidService;
import io.mosip.idrepository.core.util.EnvUtil;
import io.mosip.kernel.core.http.ResponseWrapper;
import io.mosip.kernel.core.logger.spi.Logger;

/**
 * Draft-VID create / activate for identity publish.
 * <p>
 * Calls {@link VidService} in-process (same JVM). The former HTTP loopback to
 * {@code /idrepository/v1/vid} made {@code draft/publish} wait on Tomcat/CPU under load (I2).
 * </p>
 */
@Component
public class VidDraftHelper {

	private static final Logger mosipLogger = IdRepoLogger.getLogger(VidDraftHelper.class);

	@Autowired
	@Lazy
	private VidService<VidRequestDTO, ResponseWrapper<VidResponseDTO>, ?> vidService;

	/**
	 * Creates a draft VID for the UIN when draft-VID support is enabled.
	 *
	 * @param uin plaintext UIN
	 * @return draft VID string, or {@code null} when draft VID type is not configured
	 * @throws IdRepoAppException {@code VID_GENERATION_FAILED} on create failure
	 */
	public String generateDraftVid(String uin) throws IdRepoAppException {
		try {
			if (!EnvUtil.getIsDraftVidTypePresent()) {
				return null;
			}
			VidRequestDTO vidCreationRequest = new VidRequestDTO();
			vidCreationRequest.setUin(uin);
			vidCreationRequest.setVidType(EnvUtil.getDraftVidType());
			vidCreationRequest.setVidStatus(DRAFT_STATUS);
			ResponseWrapper<VidResponseDTO> vidResponse = vidService.generateVid(vidCreationRequest);
			if (vidResponse == null || vidResponse.getResponse() == null
					|| vidResponse.getResponse().getVid() == null) {
				throw new IdRepoAppException(VID_GENERATION_FAILED);
			}
			return vidResponse.getResponse().getVid();
		} catch (IdRepoAppException e) {
			mosipLogger.error(IdRepoSecurityManager.getUser(), "VidDraftHelper", "generateDraftVid",
					ExceptionUtils.getStackTrace(e));
			throw e;
		} catch (Exception e) {
			mosipLogger.error(IdRepoSecurityManager.getUser(), "VidDraftHelper", "generateDraftVid",
					ExceptionUtils.getStackTrace(e));
			throw new IdRepoAppException(VID_GENERATION_FAILED, e);
		}
	}

	/**
	 * Activates a previously created draft VID.
	 *
	 * @param draftVid draft VID; no-op when {@code null}
	 * @throws IdRepoAppException {@code VID_GENERATION_FAILED} on update failure
	 */
	public void activateDraftVid(String draftVid) throws IdRepoAppException {
		try {
			if (Objects.isNull(draftVid)) {
				return;
			}
			VidRequestDTO vidUpdationRequest = new VidRequestDTO();
			vidUpdationRequest.setVidStatus(EnvUtil.getVidActiveStatus());
			vidService.updateVid(draftVid, vidUpdationRequest);
		} catch (IdRepoAppException e) {
			mosipLogger.error(IdRepoSecurityManager.getUser(), "VidDraftHelper", "activateDraftVid",
					ExceptionUtils.getStackTrace(e));
			throw e;
		} catch (Exception e) {
			mosipLogger.error(IdRepoSecurityManager.getUser(), "VidDraftHelper", "activateDraftVid",
					ExceptionUtils.getStackTrace(e));
			throw new IdRepoAppException(VID_GENERATION_FAILED, e);
		}
	}
}
