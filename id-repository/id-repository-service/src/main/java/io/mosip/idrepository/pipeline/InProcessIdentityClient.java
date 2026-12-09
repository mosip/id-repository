package io.mosip.idrepository.pipeline;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import io.micrometer.core.instrument.MeterRegistry;

import io.mosip.idrepository.credential.store.constant.CredentialConstants;
import io.mosip.idrepository.credential.store.exception.IdRepoException;
import io.mosip.idrepository.core.constant.IdRepoConstants;
import io.mosip.idrepository.core.constant.IdRepoErrorConstants;
import io.mosip.idrepository.core.constant.IdType;
import io.mosip.idrepository.core.dto.CredentialServiceRequestDto;
import io.mosip.idrepository.core.dto.IdResponseDTO;
import io.mosip.idrepository.core.exception.IdRepoAppException;
import io.mosip.idrepository.core.logger.IdRepoLogger;
import io.mosip.idrepository.core.security.IdRepoSecurityManager;
import io.mosip.idrepository.identity.service.impl.IdRepoProxyServiceImpl;
import io.mosip.idrepository.identity.validator.IdRequestValidator;
import io.mosip.kernel.core.logger.spi.Logger;
import io.mosip.kernel.core.util.StringUtils;

/**
 * SDK adapter for identity retrieval within the consolidated ID Repository JVM.
 * <p>
 * Delegates to {@link IdRepoProxyServiceImpl} (no internal HTTP to identity REST).
 * </p>
 */
@Component
public class InProcessIdentityClient {

	private static final Logger mosipLogger = IdRepoLogger.getLogger(InProcessIdentityClient.class);

	@Value("${" + IdRepoConstants.FETCH_IDENTITY_TYPE + ":" + IdRepoConstants.FETCH_IDENTITY_TYPE_DEFAULT + "}")
	private String identityType;

	/**
	 * Max attempts including the first when retrieve hits {@code IDR-IDC-007} after publish.
	 * Config: {@link IdRepoConstants#IDENTITY_RETRIEVE_NO_RECORD_RETRY_ATTEMPTS}.
	 */
	@Value("${" + IdRepoConstants.IDENTITY_RETRIEVE_NO_RECORD_RETRY_ATTEMPTS + ":"
			+ IdRepoConstants.IDENTITY_RETRIEVE_NO_RECORD_RETRY_ATTEMPTS_DEFAULT + "}")
	private int noRecordRetryAttempts;

	/**
	 * Base sleep (ms) between retries, multiplied by attempt index.
	 * Config: {@link IdRepoConstants#IDENTITY_RETRIEVE_NO_RECORD_RETRY_SLEEP_MS}.
	 */
	@Value("${" + IdRepoConstants.IDENTITY_RETRIEVE_NO_RECORD_RETRY_SLEEP_MS + ":"
			+ IdRepoConstants.IDENTITY_RETRIEVE_NO_RECORD_RETRY_SLEEP_MS_DEFAULT + "}")
	private long noRecordRetrySleepMs;

	@Autowired
	@Lazy
	private IdRepoProxyServiceImpl idRepoProxyService;

	@Autowired
	@Lazy
	private IdRequestValidator idRequestValidator;

	/** Optional; when present, exhausted IDC-007 retries increment {@code idrepo.identity.retrieve.no_record_retries_exhausted}. */
	@Autowired(required = false)
	private MeterRegistry meterRegistry;

	/**
	 * Retrieves identity data for credential issuance (UIN, VID, or handle).
	 *
	 * @param request                  credential service request carrying the ID to retrieve
	 * @param bioAttributeFormatterMap partner-specific biometric format map
	 * @return identity response DTO
	 * @throws IdRepoException if identity retrieval fails
	 */
	public IdResponseDTO retrieveIdentity(CredentialServiceRequestDto request,
			Map<String, String> bioAttributeFormatterMap) throws IdRepoException {
		CredentialPipelineContext.State pipeline = CredentialPipelineContext.get();
		// Prefer the pipeline UIN so handle and UIN credentials share one extract/retrieve.
		String cacheId = pipeline != null && pipeline.getPlainIndividualId() != null
				? pipeline.getPlainIndividualId()
				: request.getId();
		String cacheKey = buildIdentityCacheKey(cacheId, bioAttributeFormatterMap);
		try {
			if (pipeline != null) {
				return pipeline.getIdentityCache().computeIfAbsent(cacheKey, key -> {
					try {
						return doRetrieveIdentity(request, bioAttributeFormatterMap);
					} catch (IdRepoAppException e) {
						throw new IdentityRetrieveUncheckedException(e);
					}
				});
			}
			return doRetrieveIdentity(request, bioAttributeFormatterMap);
		} catch (IdentityRetrieveUncheckedException e) {
			throw new IdRepoException(e.getCause());
		} catch (IdRepoAppException e) {
			throw new IdRepoException(e);
		} catch (Exception e) {
			throw new IdRepoException(e);
		}
	}

	private IdResponseDTO doRetrieveIdentity(CredentialServiceRequestDto request,
			Map<String, String> bioAttributeFormatterMap) throws IdRepoAppException {
		IdType idType = resolveIdType(request);
		Map<String, String> extractionFormats = new HashMap<>();
		if (bioAttributeFormatterMap != null) {
			putIfPresent(extractionFormats, CredentialConstants.FINGER,
					bioAttributeFormatterMap.get(CredentialConstants.FINGER));
			putIfPresent(extractionFormats, CredentialConstants.FACE,
					bioAttributeFormatterMap.get(CredentialConstants.FACE));
			putIfPresent(extractionFormats, CredentialConstants.IRIS,
					bioAttributeFormatterMap.get(CredentialConstants.IRIS));
		}
		return retrieveWithNoRecordRetry(
				() -> idRepoProxyService.retrieveIdentity(request.getId(), idType, identityType, extractionFormats),
				idType.name());
	}

	/**
	 * Builds a stable cache key so partners with the same id + bio formats share one retrieve.
	 */
	static String buildIdentityCacheKey(String id, Map<String, String> bioAttributeFormatterMap) {
		if (bioAttributeFormatterMap == null || bioAttributeFormatterMap.isEmpty()) {
			return id + "|";
		}
		return id + "|" + bioAttributeFormatterMap.entrySet().stream()
				.sorted(Map.Entry.comparingByKey())
				.map(e -> e.getKey() + "=" + e.getValue())
				.reduce((a, b) -> a + "&" + b)
				.orElse("");
	}

	/** Wraps checked identity failures for {@code ConcurrentMap#computeIfAbsent}. */
	private static final class IdentityRetrieveUncheckedException extends RuntimeException {
		private static final long serialVersionUID = 1L;

		private IdentityRetrieveUncheckedException(IdRepoAppException cause) {
			super(cause);
		}
	}

	/**
	 * Retrieves identity by plain UIN for VID lifecycle validation (e.g. active status check).
	 * <p>
	 * Runs with {@link Propagation#NOT_SUPPORTED} so any active outer identity transaction
	 * (such as V1 {@code publishDraft} calling {@code generateDraftVid} before {@code addIdentity})
	 * is suspended; otherwise a caught {@code NO_RECORD_FOUND} from {@code retrieveIdentity}
	 * marks the outer transaction rollback-only and triggers {@code UnexpectedRollbackException}
	 * ({@code IDR-IDC-004}) at commit.
	 * </p>
	 *
	 * @param uin plain UIN
	 * @return identity response DTO
	 * @throws IdRepoAppException when identity is missing or not active
	 */
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public IdResponseDTO retrieveIdentityByUin(String uin) throws IdRepoAppException {
		// Direct lookup without NO_RECORD_FOUND retries: draft VID create expects a missing UIN
		// (allowMissingUin=true) and retrying 4x sleeps 350ms+ per packet while holding threads.
		return idRepoProxyService.retrieveIdentity(uin, IdType.UIN, identityType, Collections.emptyMap());
	}

	@FunctionalInterface
	private interface IdentityRetrieveCall {
		IdResponseDTO get() throws IdRepoAppException;
	}

	private IdResponseDTO retrieveWithNoRecordRetry(IdentityRetrieveCall call, String idTypeLabel)
			throws IdRepoAppException {
		// @Value is unset under plain Mockito (@InjectMocks); treat < 1 as a single attempt.
		int maxAttempts = Math.max(1, noRecordRetryAttempts);
		IdRepoAppException lastRetryable = null;
		for (int attempt = 1; attempt <= maxAttempts; attempt++) {
			try {
				return call.get();
			} catch (IdRepoAppException e) {
				if (!isRetryableIdentityMiss(e)) {
					throw e;
				}
				if (attempt == maxAttempts) {
					recordNoRecordRetriesExhausted(idTypeLabel, e.getErrorCode());
					mosipLogger.error(IdRepoSecurityManager.getUser(), getClass().getSimpleName(),
							"retrieveWithNoRecordRetry",
							e.getErrorCode() + " exhausted " + maxAttempts + " attempts for idType="
									+ idTypeLabel);
					throw e;
				}
				lastRetryable = e;
				mosipLogger.warn(IdRepoSecurityManager.getUser(), getClass().getSimpleName(),
						"retrieveWithNoRecordRetry",
						e.getErrorCode() + " attempt " + attempt + "/" + maxAttempts + " for idType="
								+ idTypeLabel + "; retrying after " + (noRecordRetrySleepMs * attempt) + "ms");
				try {
					Thread.sleep(noRecordRetrySleepMs * attempt);
				} catch (InterruptedException ie) {
					Thread.currentThread().interrupt();
					throw e;
				}
			}
		}
		throw lastRetryable != null ? lastRetryable
				: new IdRepoAppException(IdRepoErrorConstants.UNKNOWN_ERROR);
	}

	private void recordNoRecordRetriesExhausted(String idTypeLabel, String errorCode) {
		if (meterRegistry == null) {
			return;
		}
		meterRegistry.counter("idrepo.identity.retrieve.no_record_retries_exhausted",
				"idType", idTypeLabel != null ? idTypeLabel : "unknown",
				"code", errorCode != null ? errorCode : "unknown").increment();
	}

	/**
	 * {@code IDR-IDC-007} after VID/identity publish, and DB access blips that wrap a
	 * rollback-only race while the row is still becoming visible.
	 */
	private static boolean isRetryableIdentityMiss(IdRepoAppException e) {
		if (IdRepoErrorConstants.NO_RECORD_FOUND.getErrorCode().equals(e.getErrorCode())) {
			return true;
		}
		if (!IdRepoErrorConstants.DATABASE_ACCESS_ERROR.getErrorCode().equals(e.getErrorCode())) {
			return false;
		}
		Throwable cause = e.getCause();
		while (cause != null) {
			if (cause instanceof org.springframework.transaction.UnexpectedRollbackException) {
				return true;
			}
			cause = cause.getCause();
		}
		return false;
	}

	private void putIfPresent(Map<String, String> target, String key, String value) {
		if (StringUtils.isNotEmpty(value)) {
			target.put(key, value);
		}
	}

	/**
	 * Resolves identifier type the same way as {@code GET /idrepository/v1/identity/idvid/{id}}:
	 * explicit {@code additionalData.idType} when present, otherwise UIN / VID / RID inference.
	 */
	private IdType resolveIdType(CredentialServiceRequestDto request) throws IdRepoAppException {
		Map<String, Object> additional = request.getAdditionalData();
		if (additional != null && additional.get("idType") != null) {
			return IdType.valueOf(((String) additional.get("idType")).toUpperCase());
		}
		String id = request.getId();
		if (idRequestValidator.validateUin(id)) {
			return IdType.UIN;
		}
		if (idRequestValidator.validateVid(id)) {
			return IdType.VID;
		}
		return IdType.ID;
	}
}
