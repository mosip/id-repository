package io.mosip.idrepository.credential.request.job;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import io.mosip.idrepository.credential.request.constant.CredentialStatusCode;
import io.mosip.idrepository.credential.request.dao.CredentialDao;
import io.mosip.idrepository.credential.request.entity.CredentialEntity;
import io.mosip.idrepository.core.constant.IdRepoConstants;
import io.mosip.idrepository.core.logger.IdRepoLogger;
import io.mosip.idrepository.core.security.IdRepoSecurityManager;
import io.mosip.idrepository.pipeline.CredentialIssuanceProcessor;
import io.mosip.kernel.core.exception.ExceptionUtils;
import io.mosip.kernel.core.logger.spi.Logger;

/**
 * Replays FAILED/RETRY {@code credential_transaction} rows after the synchronous
 * issuance path leaves them failed (for example extract-pool rejection / timeout).
 * <p>
 * Rows are already persisted before the first issue attempt, so this job is the durable
 * recovery path that the removed Spring Batch reprocess used to provide.
 * </p>
 */
@Component
public class CredentialRequestReprocessScheduler {

	private static final Logger LOGGER = IdRepoLogger.getLogger(CredentialRequestReprocessScheduler.class);

	private static final String[] REPROCESS_STATUSES = {
			CredentialStatusCode.FAILED.name(),
			CredentialStatusCode.RETRY.name()
	};

	@Autowired
	private CredentialDao credentialDao;

	@Autowired
	private CredentialIssuanceProcessor credentialIssuanceProcessor;

	@Value("${" + IdRepoConstants.CREDENTIAL_REQUEST_REPROCESS_PAGE_SIZE + ":25}")
	private int pageSize;

	@Value("${" + IdRepoConstants.CREDENTIAL_REQUEST_REPROCESS_MAX_RETRIES + ":5}")
	private int maxRetries;

	/**
	 * Claims a page of FAILED/RETRY rows and re-issues each with the same request id.
	 */
	@Scheduled(fixedDelayString = "${" + IdRepoConstants.CREDENTIAL_REQUEST_REPROCESS_DELAY_MS + ":30000}")
	public void reprocessFailedRequests() {
		List<CredentialEntity> claimed;
		try {
			claimed = credentialDao.claimForReprocess(REPROCESS_STATUSES, maxRetries, pageSize);
		} catch (Exception e) {
			LOGGER.error(IdRepoSecurityManager.getUser(), getClass().getSimpleName(), "reprocessFailedRequests",
					ExceptionUtils.getStackTrace(e));
			return;
		}
		if (claimed == null || claimed.isEmpty()) {
			return;
		}
		LOGGER.info(IdRepoSecurityManager.getUser(), getClass().getSimpleName(), "reprocessFailedRequests",
				"Reprocessing " + claimed.size() + " credential_transaction row(s)");
		for (CredentialEntity entity : claimed) {
			Integer retryCount = entity.getRetryCount();
			if (retryCount != null && retryCount >= maxRetries) {
				LOGGER.warn(IdRepoSecurityManager.getUser(), getClass().getSimpleName(), "reprocessFailedRequests",
						"Skipping requestId=" + entity.getRequestId() + " retryCount=" + retryCount
								+ " maxRetries=" + maxRetries);
				continue;
			}
			try {
				credentialIssuanceProcessor.issueByRequestId(entity.getRequestId());
			} catch (Exception e) {
				LOGGER.error(IdRepoSecurityManager.getUser(), getClass().getSimpleName(), "reprocessFailedRequests",
						"requestId=" + entity.getRequestId() + " " + ExceptionUtils.getStackTrace(e));
			}
		}
	}
}
