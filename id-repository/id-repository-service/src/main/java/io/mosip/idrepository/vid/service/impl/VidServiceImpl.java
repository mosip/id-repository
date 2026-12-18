package io.mosip.idrepository.vid.service.impl;

import static io.mosip.idrepository.core.constant.IdRepoConstants.DRAFT_STATUS;
import static io.mosip.idrepository.core.constant.IdRepoConstants.MASK_FUNCTION_IDENTITY_ATTRIBUTES;
import static io.mosip.idrepository.core.constant.IdRepoConstants.SPLITTER;
import static io.mosip.idrepository.core.constant.IdRepoConstants.UIN_REFID;
import static io.mosip.idrepository.core.constant.IdRepoConstants.VID_ACTIVE_STATUS;
import static io.mosip.idrepository.core.constant.IdRepoConstants.VID_EVENT_TOPIC;
import static io.mosip.idrepository.core.constant.IdRepoConstants.VID_REGENERATE_ACTIVE_STATUS;
import static io.mosip.idrepository.core.constant.IdRepoConstants.VID_REGENERATE_ALLOWED_STATUS;
import static io.mosip.idrepository.core.constant.IdRepoErrorConstants.DATABASE_ACCESS_ERROR;
import static io.mosip.idrepository.core.constant.IdRepoErrorConstants.INVALID_INPUT_PARAMETER;
import static io.mosip.idrepository.core.constant.IdRepoErrorConstants.INVALID_UIN;
import static io.mosip.idrepository.core.constant.IdRepoErrorConstants.INVALID_VID;
import static io.mosip.idrepository.core.constant.IdRepoErrorConstants.NO_RECORD_FOUND;
import static io.mosip.idrepository.core.constant.IdRepoErrorConstants.UIN_HASH_MISMATCH;
import static io.mosip.idrepository.core.constant.IdRepoErrorConstants.UIN_RETRIEVAL_FAILED;
import static io.mosip.idrepository.core.constant.IdRepoErrorConstants.VID_GENERATION_FAILED;
import static io.mosip.idrepository.core.constant.IdRepoErrorConstants.VID_POLICY_FAILED;

import java.io.Serializable;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.stream.Collectors;

import jakarta.annotation.Resource;

import org.hibernate.exception.JDBCConnectionException;
import org.mvel2.MVEL;
import org.mvel2.integration.VariableResolverFactory;
import org.mvel2.integration.impl.MapVariableResolverFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import io.mosip.idrepository.core.builder.RestRequestBuilder;
import io.mosip.idrepository.core.constant.RestServicesConstants;
import io.mosip.idrepository.core.dto.CredentialIssueRequestWrapperDto;
import io.mosip.idrepository.core.dto.IdResponseDTO;
import io.mosip.idrepository.core.dto.RestRequestDTO;
import io.mosip.idrepository.core.dto.VidInfoDTO;
import io.mosip.idrepository.core.dto.VidPolicy;
import io.mosip.idrepository.core.dto.VidRequestDTO;
import io.mosip.idrepository.core.dto.VidResponseDTO;
import io.mosip.idrepository.core.dto.VidsInfosDTO;
import io.mosip.idrepository.core.exception.IdRepoAppException;
import io.mosip.idrepository.core.exception.IdRepoAppUncheckedException;
import io.mosip.idrepository.core.exception.IdRepoDataValidationException;
import io.mosip.idrepository.core.exception.RestServiceException;
import io.mosip.idrepository.core.helper.IdRepoWebSubHelper;
import io.mosip.idrepository.core.helper.RestHelper;
import io.mosip.idrepository.core.logger.IdRepoLogger;
import io.mosip.idrepository.manager.CredentialServiceManager;
import io.mosip.idrepository.pipeline.InProcessIdentityClient;
import io.mosip.idrepository.pipeline.PendingCredentialSync;
import io.mosip.idrepository.pipeline.PendingVidNotify;
import io.mosip.idrepository.core.security.IdRepoSecurityManager;
import io.mosip.idrepository.core.spi.VidService;
import io.mosip.idrepository.core.util.EnvUtil;
import io.mosip.idrepository.core.validator.IdRepoValidationMessageHelper;
import io.mosip.idrepository.vid.entity.Vid;
import io.mosip.idrepository.vid.provider.VidPolicyProvider;
import io.mosip.idrepository.vid.repository.VidRepo;
import io.mosip.idrepository.vid.repository.VidUinEncryptSaltRepo;
import io.mosip.idrepository.vid.repository.VidUinHashSaltRepo;
import io.mosip.kernel.core.exception.ExceptionUtils;
import io.mosip.kernel.core.exception.ServiceError;
import io.mosip.kernel.core.http.ResponseWrapper;
import io.mosip.kernel.core.logger.spi.Logger;
import io.mosip.kernel.core.util.CryptoUtil;
import io.mosip.kernel.core.util.DateUtils2;
import io.mosip.kernel.core.util.UUIDUtils;
import io.mosip.kernel.core.websub.model.Event;
import io.mosip.kernel.core.websub.model.EventModel;

/**
 * Core VID service: generate, regenerate, activate/deactivate, and retrieve VIDs.
 * <p>
 * Implements {@link io.mosip.idrepository.core.spi.VidService}; uses {@code idmap} transaction manager,
 * {@link io.mosip.idrepository.vid.provider.VidPolicyProvider} for limits, and publishes WebSub events.
 * </p>
 *
 * @author Manoj SP
 * @author Prem Kumar
 */
@Component
public class VidServiceImpl implements VidService<VidRequestDTO, ResponseWrapper<VidResponseDTO>, ResponseWrapper<List<VidInfoDTO>>> {

    private static final String THROWING_NO_RECORD_FOUND_VID = "throwing NO_RECORD_FOUND_VID";

    private static final String CHECK_UIN_STATUS = "checkUinStatus";

    /**
     * The Constant VID.
     */
    private static final String VID = "vid";

    /**
     * The Constant REACTIVATE.
     */
    private static final String REACTIVATE = "reactivate";

    /**
     * The Constant DEACTIVATE.
     */
    private static final String DEACTIVATE = "deactivate";

    /**
     * The Constant REGENERATE_VID.
     */
    private static final String REGENERATE_VID = "regenerateVid";

    /**
     * The Constant UPDATE_VID.
     */
    private static final String UPDATE_VID = "updateVid";

    /**
     * The Constant CREATE_VID.
     */
    private static final String CREATE_VID = "createVid";

    /**
     * The Constant RETRIEVE_UIN_BY_VID.
     */
    private static final String RETRIEVE_UIN_BY_VID = "retrieveUinByVid";

    /**
     * Logger for this class.
     */
    private Logger mosipLogger = IdRepoLogger.getLogger(VidServiceImpl.class);

    /**
     * The Constant EXPIRED.
     */
    private static final String EXPIRED = "EXPIRED";

    /**
     * The Constant ID_REPO_VID_SERVICE.
     */
    private static final String ID_REPO_VID_SERVICE = "VidService";

    /**
     * Uin ref id.
     */
    @Value("${" + UIN_REFID + "}")
    private String uinRefId;

    /**
     * Vid event topic.
     */
    @Value("${" + VID_EVENT_TOPIC + "}")
    private String vidEventTopic;

    /**
     * Vid active status.
     */
    @Value("${" + VID_ACTIVE_STATUS + "}")
    private String vidActiveStatus;

    /**
     * Allowed status.
     */
    @Value("${" + VID_REGENERATE_ALLOWED_STATUS + "}")
    private String allowedStatus;

    /**
     * Vid repo.
     */
    @Autowired
    private VidRepo vidRepo;

    /**
     * Rest builder.
     */
    @Autowired
    private RestRequestBuilder restBuilder;

    /**
     * Rest helper.
     */
    @Autowired
    private RestHelper restHelper;

    /**
     * Policy provider.
     */
    @Autowired
    private VidPolicyProvider policyProvider;

    /**
     * Security manager.
     */
    @Autowired
    private IdRepoSecurityManager securityManager;

    /**
     * The Uin Hash Salt Repo (idmap database).
     */
    @Autowired
    private VidUinHashSaltRepo uinHashSaltRepo;

    @Autowired
    private VidUinEncryptSaltRepo uinEncryptSaltRepo;

    /**
     * Id.
     */
    @Resource(name = "vidIdMap")
    private Map<String, String> id;

    @Autowired
    @Lazy
    /** Credential service manager. */
    private CredentialServiceManager credentialServiceManager;

    @Autowired
    /** Websub helper. */
    private IdRepoWebSubHelper websubHelper;

    @Autowired
    private Environment env;

    @Autowired
    private InProcessIdentityClient inProcessIdentityClient;

    /**
     * Post-commit pool for VID credential notify (same pool as identity credential drain).
     * Avoids {@code SimpleAsyncTaskExecutor} racing an uncommitted identity row (I3).
     */
    @Autowired(required = false)
    @Qualifier("credentialAfterCommitExecutor")
    private Executor credentialAfterCommitExecutor;

    @Autowired(required = false)
    @Qualifier("vidTransactionManager")
    private PlatformTransactionManager vidTransactionManager;

    /**
     * Function factory.
     */
    @Autowired(required = true)
    @Qualifier("mask")
    VariableResolverFactory functionFactory;

    /**
     * Identity attribute.
     */
    @Value("${" + MASK_FUNCTION_IDENTITY_ATTRIBUTES + "}")
    private String identityAttribute;

    /*
     * (non-Javadoc)
     *
     * @see io.mosip.idrepository.core.spi.VidService#createVid(java.lang.Object)
     */
    /**
     * Creates a VID for the given UIN and type.
     * <p>
     * When {@code vidStatus} is {@link IdRepoConstants#DRAFT_STATUS}, performs a draft create:
     * identity may be missing (new registration), but an existing {@code DEACTIVATED} /
     * {@code BLOCKED} UIN is rejected. Otherwise requires an {@code ACTIVATED} UIN and
     * persists an active VID.
     * </p>
     *
     * @param vidRequest UIN, vidType, and optional draft {@code vidStatus}
     * @return response wrapper with created VID and status
     * @throws IdRepoAppException when the UIN is ineligible, policy fails, or persistence fails
     */
    /**
     * Runs without a VID DB transaction so {@code checkUinStatus}, HTTP {@code idgenerator/vid},
     * and hashing/crypto never hold an {@code idmap-pool} connection; only the short
     * {@code vidRepo.save*} writes open a {@code vidTransactionManager} transaction.
     */
    @Override
    public ResponseWrapper<VidResponseDTO> generateVid(VidRequestDTO vidRequest) throws IdRepoAppException {
        String uin = vidRequest.getUin();
        try {
            Vid vid;
            boolean draft = Objects.nonNull(vidRequest.getVidStatus())
                    && vidRequest.getVidStatus().contentEquals(DRAFT_STATUS);
            if (draft) {
                checkUinStatus(uin, true);
                vid = generateVid(uin, vidRequest.getVidType(), DRAFT_STATUS);
            } else {
                vid = generateVidWithActiveUin(uin, vidRequest.getVidType());
            }
            VidResponseDTO responseDTO = new VidResponseDTO();
            responseDTO.setVid(vid.getVid());
            responseDTO.setVidStatus(vid.getStatusCode());
            return buildResponse(responseDTO, id.get("create"));
        } catch (IdRepoAppUncheckedException e) {
            mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, CREATE_VID,
                    "\n" + e.getMessage());
            throw new IdRepoAppException(e.getErrorCode(), e.getErrorText(), e);
        } catch (DataAccessException | TransactionException | JDBCConnectionException e) {
            mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, CREATE_VID, e.getMessage());
            throw new IdRepoAppException(DATABASE_ACCESS_ERROR, e);
        }
    }

    /**
     * Creates an active VID only after verifying the UIN is registered/activated.
     *
     * @param uin     plaintext UIN
     * @param vidType perpetual / temporary (policy key)
     * @return persisted VID entity with active status
     * @throws IdRepoAppException when the UIN is missing, inactive, or create fails
     */
    private Vid generateVidWithActiveUin(String uin, String vidType) throws IdRepoAppException {
        checkUinStatus(uin, false);
        return generateVid(uin, vidType, EnvUtil.getVidActiveStatus());
    }

    /**
     * This method will generate Vid and send back the Vid Object as Response.
     *
     * @param uin     the uin
     * @param vidType the vid type
     * @return the vid
     * @throws IdRepoAppException the id repo app exception
     */
    private Vid generateVid(String uin, String vidType, String vidStatus) throws IdRepoAppException {
        int saltId = securityManager.getSaltKeyForId(uin);
        String encryptSalt = uinEncryptSaltRepo.retrieveSaltById(saltId);
        String hashSalt = uinHashSaltRepo.retrieveSaltById(saltId);
        String uinToEncrypt = saltId + SPLITTER + uin + SPLITTER + encryptSalt;
        String uinHash = String.valueOf(saltId) + SPLITTER
                + securityManager.hashwithSalt(uin.getBytes(), CryptoUtil.decodePlainBase64(hashSalt));
        LocalDateTime currentTime = DateUtils2.getUTCCurrentDateTime();
        List<Vid> vidDetails = vidRepo.findByUinHashAndStatusCodeAndVidTypeCodeAndExpiryDTimesAfter(uinHash, vidStatus,
                vidType, currentTime);
        Collections.sort(vidDetails);
        VidPolicy policy = policyProvider.getPolicy(vidType);
        if (Objects.isNull(vidDetails) || vidDetails.isEmpty() || vidDetails.size() < policy.getAllowedInstances()) {
            String vidRefId = UUIDUtils
                    .getUUID(UUIDUtils.NAMESPACE_OID, uin + SPLITTER + DateUtils2.getUTCCurrentDateTime()).toString();
            String generatedVid = generateVid();
            Vid vidEntity = new Vid(vidRefId, generatedVid, uinHash, uinToEncrypt, vidType, currentTime,
                    Objects.nonNull(policy.getValidForInMinutes())
                            ? DateUtils2.getUTCCurrentDateTime().plusMinutes(policy.getValidForInMinutes())
                            : LocalDateTime.MAX.withYear(9999),
                    vidStatus, IdRepoSecurityManager.getUser(), currentTime, null, null, false, null);
            // Pre-encrypt UIN outside the VID DB transaction so IdRepoVidEntityInterceptor
            // does not call Keymanager over HTTP while holding an idmap-pool connection.
            preEncryptVidUin(vidEntity, uinToEncrypt);
            boolean isDraft = vidStatus.contentEquals(DRAFT_STATUS);
            // Compute salted ID hash outside the VID DB transaction and only when notify will run.
            Map<String, String> idHashAndAttributes = isDraft
                    ? Collections.emptyMap()
                    : getIdHashAndAttributesForIDAEvent(vidEntity.getVid());
            return executeInVidTx(() -> {
                Vid saved = vidRepo.save(vidEntity);
                // Notify after save and only after this VID TX commits (I3 read-after-write).
                if (!isDraft) {
                    notify(uin, vidStatus, Collections.singletonList(createVidInfo(saved, idHashAndAttributes)), false);
                }
                return saved;
            });
        } else if (vidDetails.size() == policy.getAllowedInstances() && Boolean.TRUE.equals(policy.getAutoRestoreAllowed())) {
            Vid vidObject = vidDetails.get(0);
            boolean isDraft = vidStatus.contentEquals(DRAFT_STATUS);
            Map<String, String> idHashAndAttributes = isDraft
                    ? Collections.emptyMap()
                    : getIdHashAndAttributesForIDAEvent(vidObject.getVid());
            final String vidId = vidObject.getId();
            final String restoreStatus = policy.getRestoreOnAction();
            // The stored UIN is already valid ciphertext for this UIN, so it is left as stored.
            executeInVidTx(() -> {
                Vid managed = loadVidForUpdateInTx(vidId);
                managed.setStatusCode(restoreStatus);
                managed.setUpdatedBy(IdRepoSecurityManager.getUser());
                managed.setUpdatedDTimes(DateUtils2.getUTCCurrentDateTime());
                vidRepo.saveAndFlush(managed);
                if (!isDraft) {
                    notify(uin, EnvUtil.getVidDeactivatedStatus(),
                            Collections.singletonList(createVidInfo(managed, idHashAndAttributes)), true);
                }
                return managed;
            });
            return generateVid(uin, vidType, vidStatus);
        } else {
            mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, CREATE_VID,
                    "throwing vid creation failed");
            throw new IdRepoAppException(VID_POLICY_FAILED);
        }
    }

    /**
     * Encrypts {@code saltId_uin_encryptSalt} via Keymanager outside any DB transaction so
     * {@code IdRepoVidEntityInterceptor} skips the remote call while holding an {@code idmap-pool}
     * connection. Falls back to leaving {@code uinToEncrypt} untouched if {@code encryptWithSalt}
     * returns {@code null} (e.g. unstubbed mock in unit tests).
     */
    private void preEncryptVidUin(Vid vidEntity, String uinToEncrypt) throws IdRepoAppException {
        String[] parts = uinToEncrypt.split(SPLITTER);
        if (parts.length == 3) {
            byte[] encrypted = securityManager.encryptWithSalt(parts[1].getBytes(),
                    CryptoUtil.decodePlainBase64(parts[2]), uinRefId);
            if (encrypted != null) {
                vidEntity.setUin(parts[0] + SPLITTER + new String(encrypted));
                vidEntity.setUinEncrypted(true);
                return;
            }
        }
        vidEntity.setUin(uinToEncrypt);
    }

    /**
     * Executes a short VID DB write inside {@code vidTransactionManager} when running in Spring,
     * or directly when {@code vidTransactionManager} is absent in plain Mockito unit tests.
     */
    private <T> T executeInVidTx(java.util.function.Supplier<T> action) {
        if (vidTransactionManager == null) {
            return action.get();
        }
        return new TransactionTemplate(vidTransactionManager).execute(status -> action.get());
    }

    /**
     * Loads a VID row inside the current VID transaction so it can be updated. The row's UIN
     * column already holds {@code saltId_ciphertext}; the entity is marked as encrypted so
     * {@code IdRepoVidEntityInterceptor} does not encrypt it again on flush. Must be called from
     * within {@link #executeInVidTx}.
     *
     * @param vidId primary key of the VID row
     * @return the managed VID entity
     */
    private Vid loadVidForUpdateInTx(String vidId) {
        Vid managed = vidRepo.findById(vidId)
                .orElseThrow(() -> new IdRepoAppUncheckedException(NO_RECORD_FOUND));
        managed.setUinEncrypted(true);
        return managed;
    }

    /**
     * Generate vid.
     *
     * @return the vid
     * @throws IdRepoAppException the id repo app exception
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private String generateVid() throws IdRepoAppException {
        try {
            ResponseWrapper response = restHelper.requestSync(
                    restBuilder.buildRequest(RestServicesConstants.VID_GENERATOR_SERVICE, null, ResponseWrapper.class));
            return ((Map<String, String>) response.getResponse()).get(VID);
        } catch (IdRepoDataValidationException e) {
            mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, "generateVID",
                    "\n" + e.getMessage());
            throw new IdRepoAppException(INVALID_INPUT_PARAMETER.getErrorCode(), e.getErrorText());
        } catch (RestServiceException e) {
            mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, CREATE_VID, e.getErrorText());
            throw new IdRepoAppException(VID_GENERATION_FAILED);
        }
    }

    /**
     * Ensures the UIN is registered/activated (identity must exist).
     *
     * @param uin plaintext UIN
     * @throws IdRepoAppException if the UIN is missing, inactive, or retrieval fails
     * @see #checkUinStatus(String, boolean)
     */
    private void checkUinStatus(String uin) throws IdRepoAppException {
        checkUinStatus(uin, false);
    }

    /**
     * Ensures the UIN is eligible for VID create / retrieve.
     * <p>
     * When the identity exists, only the configured registered status (typically
     * {@code ACTIVATED}) is accepted — {@code DEACTIVATED} / {@code BLOCKED} (and any other
     * non-registered status) fail with {@link IdRepoErrorConstants#INVALID_UIN}. Missing
     * identity is allowed only when {@code allowMissingUin} is {@code true} (draft VID
     * during new registration before publish).
     * </p>
     *
     * @param uin             plaintext UIN
     * @param allowMissingUin when {@code true}, {@code NO_RECORD_FOUND} is treated as eligible
     * @throws IdRepoAppException if the UIN is missing (and not allowed), inactive, or retrieval fails
     */
    private void checkUinStatus(String uin, boolean allowMissingUin) throws IdRepoAppException {
        try {
            IdResponseDTO identityResponse = inProcessIdentityClient.retrieveIdentityByUin(uin);
            String uinStatus = identityResponse.getResponse().getStatus();
            if (!uinStatus.equals(EnvUtil.getUinActiveStatus())) {
                throw new IdRepoAppException(INVALID_UIN.getErrorCode(),
                        String.format(INVALID_UIN.getErrorMessage(), IdRepoValidationMessageHelper
                                .invalidRegisteredUinStatus(uinStatus, EnvUtil.getUinActiveStatus())));
            }
        } catch (IdRepoAppException e) {
            if (NO_RECORD_FOUND.getErrorCode().equals(e.getErrorCode())) {
                if (allowMissingUin) {
                    mosipLogger.debug(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, CHECK_UIN_STATUS,
                            "UIN not yet published; allowing draft VID create");
                    return;
                }
                mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, CHECK_UIN_STATUS,
                        "throwing no record found");
                throw new IdRepoAppException(NO_RECORD_FOUND);
            }
            mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, CHECK_UIN_STATUS,
                    "\n" + e.getMessage());
            throw e;
        } catch (Exception e) {
            mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, CHECK_UIN_STATUS,
                    "throwing UIN_RETRIEVAL_FAILED");
            throw new IdRepoAppException(UIN_RETRIEVAL_FAILED, e);
        }
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * io.mosip.idrepository.core.spi.VidService#retrieveUinByVid(java.lang.String)
     */
    @Override
    /**
     * Retrieve uin by vid.
     * @param vid vid
     * @return response wrapper<vid response dto>
     */
    public ResponseWrapper<VidResponseDTO> retrieveUinByVid(String vid) throws IdRepoAppException {
        try {
            Vid vidObject = retrieveVidEntity(vid);
            if (vidObject != null) {
                String decryptedUin = decryptUin(vidObject.getUin(), vidObject.getUinHash());
                List<String> uinList = Arrays.asList(decryptedUin.split(SPLITTER));
                checkExpiry(vidObject.getExpiryDTimes());
                checkStatus(vidObject.getStatusCode());
                checkUinStatus(uinList.get(1));
                VidResponseDTO resDTO = new VidResponseDTO();
                resDTO.setUin(uinList.get(1));
                return buildResponse(resDTO, id.get("read"));
            } else {
                mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, RETRIEVE_UIN_BY_VID,
                        THROWING_NO_RECORD_FOUND_VID);
                throw new IdRepoAppException(NO_RECORD_FOUND);
            }
        } catch (IdRepoAppUncheckedException e) {
            mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, RETRIEVE_UIN_BY_VID,
                    "\n" + e.getMessage());
            throw new IdRepoAppException(e.getErrorCode(), e.getErrorText(), e);
        } catch (DataAccessException | TransactionException | JDBCConnectionException e) {
            mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, RETRIEVE_UIN_BY_VID,
                    e.getMessage());
            throw new IdRepoAppException(DATABASE_ACCESS_ERROR, e);
        }
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * io.mosip.idrepository.core.spi.VidService#retrieveUinByVid(java.lang.String)
     */
    @Override
    /**
     * Retrieve vids by uin.
     * @param uin uin
     * @return vids infos dto
     */
    public VidsInfosDTO retrieveVidsByUin(String uin) throws IdRepoAppException {
        try {
            int saltId = securityManager.getSaltKeyForId(uin);
            String hashSalt = uinHashSaltRepo.retrieveSaltById(saltId);
            String uinHash = String.valueOf(saltId) + SPLITTER
                    + securityManager.hashwithSalt(uin.getBytes(), CryptoUtil.decodePlainBase64(hashSalt));
            List<Vid> vidList = vidRepo.findByUinHashAndStatusCodeAndExpiryDTimesAfter(uinHash,
                    EnvUtil.getVidActiveStatus(), DateUtils2.getUTCCurrentDateTime());
            // Get the salted ID Hash before modifiying the vid entity, otherwise result in
            // onFlushDirty call in the interceptor resulting in inconsistently encrypted
            // UIN value in VID entity
            if (!vidList.isEmpty()) {
                List<VidInfoDTO> vidInfos = vidList.stream()
                        .map(vid -> createVidInfo(vid, getIdHashAndAttributesForIDAEvent(vid.getVid())))
                        .collect(Collectors.toList());
                VidsInfosDTO response = new VidsInfosDTO();
                response.setResponse(vidInfos);
                return response;
            } else {
                mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, "retrieveVidsByUin",
                        THROWING_NO_RECORD_FOUND_VID);
                throw new IdRepoAppException(NO_RECORD_FOUND);
            }
        } catch (IdRepoAppUncheckedException e) {
            mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, RETRIEVE_UIN_BY_VID,
                    "\n" + e.getMessage());
            throw new IdRepoAppException(e.getErrorCode(), e.getErrorText(), e);
        } catch (DataAccessException | TransactionException | JDBCConnectionException e) {
            mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, RETRIEVE_UIN_BY_VID,
                    e.getMessage());
            throw new IdRepoAppException(DATABASE_ACCESS_ERROR, e);
        }
    }

    /*
     * (non-Javadoc)
     *
     * @see io.mosip.idrepository.core.spi.VidService#updateVid(java.lang.String,
     * java.lang.Object)
     */
    /**
     * Runs without a VID DB transaction so {@code decryptUin} (Keymanager HTTP) and
     * {@code getIdHashAndAttributesForIDAEvent} never hold an {@code idmap-pool} connection;
     * only the short {@code vidRepo.saveAndFlush} (+ {@code notify}) opens a
     * {@code vidTransactionManager} transaction.
     */
    @Override
    public ResponseWrapper<VidResponseDTO> updateVid(String vid, VidRequestDTO request) throws IdRepoAppException {
        try {
            String vidStatus = request.getVidStatus();
            Vid vidObject = retrieveVidEntity(vid);
            if (Objects.isNull(vidObject)) {
                mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, UPDATE_VID,
                        THROWING_NO_RECORD_FOUND_VID);
                throw new IdRepoAppException(NO_RECORD_FOUND);
            }
            checkExpiry(vidObject.getExpiryDTimes());
            // MOSIP-45860 / MOSIP-45861: only ACTIVE (or DRAFT→ACTIVE) may change status.
            // Updating REVOKED/USED/etc. must not notify partners again (including as CREATE/NEW).
            checkStatus(vidObject.getStatusCode());
            String decryptedUin = decryptUin(vidObject.getUin(), vidObject.getUinHash());
            VidPolicy policy = policyProvider.getPolicy(vidObject.getVidTypeCode());
            VidResponseDTO response = updateVidStatus(vidStatus, vidObject, decryptedUin, policy);
            return buildResponse(response, id.get("update"));
        } catch (IdRepoAppUncheckedException e) {
            mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, UPDATE_VID, "\n" + e.getMessage());
            throw new IdRepoAppException(e.getErrorCode(), e.getErrorText(), e);
        } catch (DataAccessException | TransactionException | JDBCConnectionException e) {
            mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, UPDATE_VID, e.getMessage());
            throw new IdRepoAppException(DATABASE_ACCESS_ERROR, e);
        }
    }

    /**
     * This method will update the status and VidResponseDTO will be sent back as
     * response.
     *
     * @param vidStatus    the vid status
     * @param vidObject    the vid object
     * @param decryptedUin the decrypted uin
     * @param policy       the policy
     * @return VidResponseDTO
     * @throws IdRepoAppException the id repo app exception
     */
    private VidResponseDTO updateVidStatus(String vidStatus, Vid vidObject, String decryptedUin, VidPolicy policy)
            throws IdRepoAppException {
        String uin = Arrays.asList(decryptedUin.split(SPLITTER)).get(1);
        // Get the salted ID Hash before modifiying the vid entity, otherwise result in
        // onFlushDirty call in the interceptor resulting in inconsistently encrypted
        // UIN value in VID entity
        Map<String, String> idHashAndAttributes = getIdHashAndAttributesForIDAEvent(vidObject.getVid());
        if (!(vidStatus.equals(EnvUtil.getVidUnlimitedTxnStatus())
                && Objects.isNull(policy.getAllowedTransactions()))) {
            final String vidId = vidObject.getId();
            executeInVidTx(() -> {
                // Managed copy in this transaction; its UIN stays as stored (already encrypted).
                Vid managed = loadVidForUpdateInTx(vidId);
                managed.setStatusCode(vidStatus);
                managed.setUpdatedBy(IdRepoSecurityManager.getUser());
                managed.setUpdatedDTimes(DateUtils2.getUTCCurrentDateTime());
                vidRepo.saveAndFlush(managed);
                VidInfoDTO vidInfo = createVidInfo(managed, idHashAndAttributes);
                // CREATE/NEW credential notify only when the new status is ACTIVE; otherwise IDA update path.
                boolean activeTarget = EnvUtil.getVidActiveStatus().equalsIgnoreCase(vidStatus);
                notify(uin, vidStatus, Collections.singletonList(vidInfo), !activeTarget);
                return managed;
            });
            vidObject.setStatusCode(vidStatus);
        }
        VidResponseDTO response = new VidResponseDTO();
        response.setVidStatus(vidObject.getStatusCode());
        if (Boolean.TRUE.equals(policy.getAutoRestoreAllowed()) && policy.getRestoreOnAction().equals(vidStatus)) {
            Vid createVidResponse = generateVidWithActiveUin(uin, vidObject.getVidTypeCode());
            VidResponseDTO restoredVidDTO = new VidResponseDTO();
            restoredVidDTO.setVid(createVidResponse.getVid());
            restoredVidDTO.setVidStatus(createVidResponse.getStatusCode());
            response.setRestoredVid(restoredVidDTO);
        }
        return response;
    }

    private Map<String, String> getIdHashAndAttributesForIDAEvent(String id) {
        //Note this ID Hash is only to be sent in IDA event.
        return securityManager.getIdHashAndAttributesWithSaltModuloByPlainIdHash(id, uinHashSaltRepo::retrieveSaltById);
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * io.mosip.idrepository.core.spi.VidService#regenerateVid(java.lang.String)
     */
    @Override
    public ResponseWrapper<VidResponseDTO> regenerateVid(String vid) throws IdRepoAppException {
        try {
            Vid vidObject = retrieveVidEntity(vid);
            if (Objects.isNull(vidObject)) {
                mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, REGENERATE_VID,
                        THROWING_NO_RECORD_FOUND_VID);
                throw new IdRepoAppException(NO_RECORD_FOUND);
            }
            VidPolicy policy = policyProvider.getPolicy(vidObject.getVidTypeCode());
            if (Boolean.TRUE.equals(policy.getAutoRestoreAllowed())) {
                mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, REGENERATE_VID,
                        "throwing Vid Regeneration Failed");
                throw new IdRepoAppException(VID_POLICY_FAILED);
            }
            checkRegenerateStatus(vidObject.getStatusCode());
            String decryptedUin = decryptUin(vidObject.getUin(), vidObject.getUinHash());
            updateVidStatus(VID_REGENERATE_ACTIVE_STATUS, vidObject, decryptedUin, policy);
            List<String> uinList = Arrays.asList(decryptedUin.split(SPLITTER));
            VidResponseDTO response = new VidResponseDTO();
            Vid generateVidObject = generateVidWithActiveUin(uinList.get(1), vidObject.getVidTypeCode());
            response.setVid(generateVidObject.getVid());
            response.setVidStatus(generateVidObject.getStatusCode());
            return buildResponse(response, id.get("regenerate"));
        } catch (IdRepoAppUncheckedException e) {
            mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, REGENERATE_VID,
                    "\n" + e.getMessage());
            throw new IdRepoAppException(e.getErrorCode(), e.getErrorText(), e);
        } catch (DataAccessException | TransactionException | JDBCConnectionException e) {
            mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, REGENERATE_VID, e.getMessage());
            throw new IdRepoAppException(DATABASE_ACCESS_ERROR, e);
        }
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * io.mosip.idrepository.core.spi.VidService#deactivateVIDsForUIN(java.lang.
     * String)
     */
    @Override
    public ResponseWrapper<VidResponseDTO> deactivateVIDsForUIN(String uin) throws IdRepoAppException {
        return applyVIDStatus(uin, EnvUtil.getVidDeactivatedStatus(), DEACTIVATE, EnvUtil.getVidActiveStatus());
    }

    /*
     * (non-Javadoc)
     *
     * @see
     * io.mosip.idrepository.core.spi.VidService#reactivateVIDsForUIN(java.lang.
     * String)
     */
    @Override
    public ResponseWrapper<VidResponseDTO> reactivateVIDsForUIN(String uin) throws IdRepoAppException {
        return applyVIDStatus(uin, EnvUtil.getVidActiveStatus(), REACTIVATE, EnvUtil.getVidDeactivatedStatus());
    }

    /**
     * Apply VID status.
     *
     * @param uin                        the uin
     * @param status                     the status
     * @param idType                     the id type
     * @param vidStatusToRetrieveVIDList the vid status to retrieve VID list
     * @return the response wrapper
     * @throws IdRepoAppException the id repo app exception
     */
    private ResponseWrapper<VidResponseDTO> applyVIDStatus(String uin, String status, String idType,
                                                           String vidStatusToRetrieveVIDList) throws IdRepoAppException {
        int saltId = securityManager.getSaltKeyForId(uin);
        String hashSalt = uinHashSaltRepo.retrieveSaltById(saltId);
        String uinHash = String.valueOf(saltId) + SPLITTER
                + securityManager.hashwithSalt(uin.getBytes(), CryptoUtil.decodePlainBase64(hashSalt));
        List<Vid> vidList = vidRepo.findByUinHashAndStatusCodeAndExpiryDTimesAfter(uinHash, vidStatusToRetrieveVIDList,
                DateUtils2.getUTCCurrentDateTime());
        if (!vidList.isEmpty()) {
            // Verify the stored UIN decrypts to this UIN and compute ID hashes before the write
            // transaction, so Keymanager HTTP calls never run while an idmap connection is held.
            decryptUin(vidList.get(0).getUin(), uinHash);
            Map<String, Map<String, String>> vidHashAttributesMap = vidList.stream().collect(Collectors.toMap(Vid::getVid, vid -> getIdHashAndAttributesForIDAEvent(vid.getVid())));
            List<VidInfoDTO> vidInfos = vidList.stream()
                    .map(vid -> createVidInfo(vid, vidHashAttributesMap.get(vid.getVid())))
                    .collect(Collectors.toList());
            List<String> vidIds = vidList.stream().map(Vid::getId).collect(Collectors.toList());
            executeInVidTx(() -> {
                // Reload in this transaction and change only status and audit fields. The UIN stays
                // as stored, so no Keymanager call is made while the idmap connection is held.
                List<Vid> managedList = vidRepo.findAllById(vidIds);
                managedList.forEach(managed -> {
                    managed.setUinEncrypted(true);
                    managed.setStatusCode(status);
                    managed.setUpdatedBy(IdRepoSecurityManager.getUser());
                    managed.setUpdatedDTimes(DateUtils2.getUTCCurrentDateTime());
                });
                vidRepo.saveAll(managedList);
                notify(uin, status, vidInfos, idType.contentEquals(DEACTIVATE));
                return null;
            });
            VidResponseDTO response = new VidResponseDTO();
            response.setVidStatus(status);
            return buildResponse(response, id.get(idType));
        } else {
            mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, "deactivateVIDsForUIN",
                    THROWING_NO_RECORD_FOUND_VID);
            throw new IdRepoAppException(NO_RECORD_FOUND);
        }
    }

    private VidInfoDTO createVidInfo(Vid vid, Map<String, String> idHashAttributes) {

        return new VidInfoDTO(vid.getVid(), vid.getVidTypeCode(), vid.getExpiryDTimes(), vid.getGeneratedDTimes(),
                policyProvider.getPolicy(vid.getVidTypeCode()).getAllowedTransactions(),
                idHashAttributes);
    }

    /**
     * This method will verify the status of vid from the allowed status available.
     *
     * @param statusCode the status code
     * @throws IdRepoAppException the id repo app exception
     */
    private void checkRegenerateStatus(String statusCode) throws IdRepoAppException {
        List<String> allowedStatusList = Arrays.stream(allowedStatus.split(",")).map(String::trim)
                .collect(Collectors.toList());
        if (!allowedStatusList.contains(statusCode)) {
            mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, "checkRegenerateStatus",
                    "throwing " + statusCode + " VID");
            throw new IdRepoAppException(INVALID_VID.getErrorCode(),
                    String.format(INVALID_VID.getErrorMessage(), IdRepoValidationMessageHelper
                            .invalidWithAllowed("status", statusCode, allowedStatusList)));
        }
    }

    /**
     * This Method will accepts vid as parameter and will return Vid Object from DB.
     *
     * @param vid the vid
     * @return the vid
     */
    private Vid retrieveVidEntity(String vid) {
        return vidRepo.findByVid(vid);
    }

    /**
     * This method will check expiry date of the vid, if vid is expired then it will
     * throw IdRepoAppException.
     *
     * @param expiryDTimes the expiry D times
     * @throws IdRepoAppException the id repo app exception
     */
    private void checkExpiry(LocalDateTime expiryDTimes) throws IdRepoAppException {
        if (!DateUtils2.after(expiryDTimes, DateUtils2.getUTCCurrentDateTime())) {
            mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, "checkExpiry",
                    "throwing Expired VID");
            throw new IdRepoAppException(INVALID_VID.getErrorCode(),
                    String.format(INVALID_VID.getErrorMessage(), EXPIRED));
        }
    }

    /**
     * Ensures the VID's <em>current</em> status allows a status-change API (PATCH / draft activate).
     * <p>
     * Only {@code ACTIVE} and {@code DRAFT} may transition. {@code REVOKED}, {@code USED},
     * {@code EXPIRED}, {@code INVALIDATED}, etc. are rejected so they are not updated or
     * re-notified (MOSIP-45860 / MOSIP-45861).
     * </p>
     *
     * @param statusCode current status from {@code vid} table
     * @throws IdRepoAppException {@link IdRepoErrorConstants#INVALID_VID} when not ACTIVE/DRAFT
     */
    private void checkStatus(String statusCode) throws IdRepoAppException {
        String activeStatus = EnvUtil.getVidActiveStatus();
        if (!(statusCode.equalsIgnoreCase(activeStatus) || statusCode.contentEquals(DRAFT_STATUS))) {
            mosipLogger.error(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, "checkStatus",
                    "throwing INVALID_VID with status - " + statusCode);
            throw new IdRepoAppException(INVALID_VID.getErrorCode(),
                    String.format(INVALID_VID.getErrorMessage(), IdRepoValidationMessageHelper.invalidWithAllowed(
                            "status", statusCode, List.of(activeStatus, DRAFT_STATUS))));
        }
    }

    /**
     * This Method is used to decrypt the UIN stored in DB.
     *
     * @param uin     the uin
     * @param uinHash the uin hash
     * @return the string
     * @throws IdRepoAppException the id repo app exception
     */
    private String decryptUin(String uin, String uinHash) throws IdRepoAppException {
        List<String> uinDetails = Arrays.stream(uin.split(SPLITTER)).collect(Collectors.toList());
        String decryptSalt = uinEncryptSaltRepo.retrieveSaltById(Integer.parseInt(uinDetails.get(0)));
        String hashSalt = uinHashSaltRepo.retrieveSaltById(Integer.parseInt(uinDetails.get(0)));
        String encryptedUin = uin.substring(uinDetails.get(0).length() + 1, uin.length());
        String decryptedUin = new String(securityManager.decryptWithSalt(CryptoUtil.decodeURLSafeBase64(encryptedUin),
                CryptoUtil.decodePlainBase64(decryptSalt), uinRefId));
        String uinHashWithSalt = uinDetails.get(0) + SPLITTER
                + securityManager.hashwithSalt(decryptedUin.getBytes(), CryptoUtil.decodePlainBase64(hashSalt));
        if (!MessageDigest.isEqual(uinHashWithSalt.getBytes(), uinHash.getBytes())) {
            throw new IdRepoAppUncheckedException(UIN_HASH_MISMATCH);
        }
        return uinDetails.get(0) + SPLITTER + decryptedUin + SPLITTER + decryptSalt;
    }

    /**
     * This Method will build the Vid Response.
     *
     * @param response the response
     * @param id       the id
     * @return the response wrapper
     */
    private ResponseWrapper<VidResponseDTO> buildResponse(VidResponseDTO response, String id) {
        ResponseWrapper<VidResponseDTO> responseDto = new ResponseWrapper<>();
        responseDto.setId(id);
        responseDto.setVersion(EnvUtil.getVidAppVersion());
        responseDto.setResponse(response);
        return responseDto;
    }

    /**
     * Schedules VID credential / IDA notification after identity visibility is guaranteed.
     * <p>
     * During {@code draft/publish}, {@code activateDraftVid} commits on the VID TM while the
     * identity TX is still open. VID {@code afterCommit} would race the uncommitted UIN (I3).
     * When {@link PendingCredentialSync} is already queued on this thread, notify is deferred to
     * {@link PendingVidNotify} and drained after the identity TX returns.
     * </p>
     * <p>
     * Standalone VID APIs still use VID {@code afterCommit}, then run on
     * {@code credentialAfterCommitExecutor} (not {@code @Async}/{@code SimpleAsyncTaskExecutor}).
     * </p>
     */
    private void notify(String uin, String status, List<VidInfoDTO> vids, boolean isUpdated) {
        // Defense in depth (MOSIP-45860): never emit CREATE/NEW credential events for
        // REVOKED/USED/EXPIRED/etc., even if the caller passed isUpdated=false by mistake.
        boolean treatAsUpdate = isUpdated || status == null
                || !EnvUtil.getVidActiveStatus().equalsIgnoreCase(status);
        final boolean updatedNotify = treatAsUpdate;
        Runnable notifyTask = () -> credentialServiceManager.notifyVIDCredentialSync(uin, status, vids, updatedNotify,
                uinHashSaltRepo::retrieveSaltById, this::credentialRequestResponseConsumer, this::idaEventConsumer);
        if (PendingCredentialSync.hasPending()) {
            PendingVidNotify.enqueue(notifyTask);
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    submitVidNotify(notifyTask);
                }
            });
        } else {
            submitVidNotify(notifyTask);
        }
    }

    private void submitVidNotify(Runnable notifyTask) {
        if (credentialAfterCommitExecutor != null) {
            try {
                credentialAfterCommitExecutor.execute(notifyTask);
                return;
            } catch (RejectedExecutionException e) {
                mosipLogger.warn(IdRepoSecurityManager.getUser(), ID_REPO_VID_SERVICE, "notify",
                        "credentialAfterCommitExecutor rejected VID notify; running sync. " + e.getMessage());
            }
        }
        notifyTask.run();
    }

    /**
     * Credential request response consumer.
     *
     * @param request  request
     * @param response response
     */
    public void credentialRequestResponseConsumer(CredentialIssueRequestWrapperDto request, Map<String, Object> response) {
        EventModel eventModel = new EventModel();
        eventModel.setTopic(vidEventTopic);
        Event event = new Event();
        event.setData(Map.of(
                "status", EnvUtil.getVidActiveStatus(),
                "request", request,
                "response", response));
        eventModel.setEvent(event);
        websubHelper.publishEvent(eventModel);
    }

    /**
     * Ida event consumer.
     *
     * @param idaEvent ida event
     */
    public void idaEventConsumer(EventModel idaEvent) {
        EventModel eventModel = new EventModel();
        eventModel.setTopic(vidEventTopic);
        Event event = new Event();
        event.setData(Map.of(
                "status", "REVOKED",
                "idaEvent", idaEvent
        ));
        eventModel.setEvent(event);
        websubHelper.publishEvent(eventModel);
    }

    private String maskData(String maskData) {
        Map<String, String> context = new HashMap<>();
        context.put("maskData", maskData);
        VariableResolverFactory myVarFactory = new MapVariableResolverFactory(context);
        myVarFactory.setNextFactory(functionFactory);
        Serializable serializable = MVEL.compileExpression(identityAttribute + "(maskData);");
        return MVEL.executeExpression(serializable, context, myVarFactory, String.class);
    }
}