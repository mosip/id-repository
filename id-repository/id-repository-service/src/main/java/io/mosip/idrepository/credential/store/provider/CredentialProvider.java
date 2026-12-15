package io.mosip.idrepository.credential.store.provider;

import io.mosip.kernel.core.util.DateUtils2;
import static io.mosip.idrepository.credential.store.constant.CredentialConstants.ADDRESS_FORMAT_FUNCTION;
import static io.mosip.idrepository.credential.store.constant.CredentialConstants.CREDENTIAL_ADDRESS_ATTRIBUTE_NAMES;
import static io.mosip.idrepository.credential.store.constant.CredentialConstants.CREDENTIAL_NAME_ATTRIBUTE_NAMES;
import static io.mosip.idrepository.credential.store.constant.CredentialConstants.CREDENTIAL_PHOTO_ATTRIBUTE_NAMES;
import static io.mosip.idrepository.credential.store.constant.CredentialConstants.FULLADDRESS;
import static io.mosip.idrepository.credential.store.constant.CredentialConstants.FULLNAME;
import static io.mosip.idrepository.credential.store.constant.CredentialConstants.IDENTITY_ATTRIBUTES;
import static io.mosip.idrepository.credential.store.constant.CredentialConstants.NAME_FORMAT_FUNCTION;

import java.io.IOException;
import java.io.InputStream;
import java.io.Serializable;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.codec.binary.Base64;
import org.apache.commons.codec.binary.StringUtils;
import org.apache.commons.io.IOUtils;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.mvel2.MVEL;
import org.mvel2.integration.VariableResolverFactory;
import org.mvel2.integration.impl.MapVariableResolverFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.mosip.biometrics.util.ConvertRequestDto;
import io.mosip.biometrics.util.face.FaceDecoder;
import io.mosip.idrepository.credential.store.constant.CredentialConstants;
import io.mosip.idrepository.credential.store.constant.JsonConstants;
import io.mosip.idrepository.common.constant.LoggerFileConstant;
import io.mosip.idrepository.credential.store.dto.AllowedKycDto;
import io.mosip.idrepository.credential.store.dto.BestFingerDto;
import io.mosip.idrepository.credential.store.dto.DataProviderResponse;
import io.mosip.idrepository.credential.store.dto.Filter;
import io.mosip.idrepository.credential.store.dto.JsonValue;
import io.mosip.idrepository.credential.store.dto.PartnerCredentialTypePolicyDto;
import io.mosip.idrepository.credential.store.dto.PolicyAttributesDto;
import io.mosip.idrepository.credential.store.dto.Source;
import io.mosip.idrepository.credential.store.exception.ApiNotAccessibleException;
import io.mosip.idrepository.credential.store.exception.CredentialFormatterException;
import io.mosip.idrepository.credential.store.exception.DataEncryptionFailureException;
import io.mosip.idrepository.credential.store.util.EncryptionUtil;
import io.mosip.idrepository.credential.store.util.JsonUtil;
import io.mosip.idrepository.credential.store.util.Utilities;
import io.mosip.idrepository.credential.store.util.VIDUtil;
import io.mosip.idrepository.config.IdRepoIoExecutor;
import io.mosip.idrepository.core.constant.IdRepoConstants;
import io.mosip.idrepository.core.builder.IdentityIssuanceProfileBuilder;
import io.mosip.idrepository.core.dto.CredentialServiceRequestDto;
import io.mosip.idrepository.core.dto.DocumentsDTO;
import io.mosip.idrepository.core.dto.IdResponseDTO;
import io.mosip.idrepository.core.dto.IdentityMapping;
import io.mosip.idrepository.core.dto.VidInfoDTO;
import io.mosip.idrepository.core.dto.VidResponseDTO;
import io.mosip.idrepository.core.logger.IdRepoLogger;
import io.mosip.idrepository.core.security.IdRepoSecurityManager;
import io.mosip.idrepository.core.util.EnvUtil;
import io.mosip.kernel.biometrics.constant.BiometricType;
import io.mosip.kernel.biometrics.entities.BDBInfo;
import io.mosip.kernel.biometrics.entities.BIR;
import io.mosip.kernel.biometrics.spi.CbeffUtil;
import io.mosip.kernel.core.exception.ExceptionUtils;
import io.mosip.kernel.core.logger.spi.Logger;
import io.mosip.kernel.core.util.CryptoUtil;
import jakarta.annotation.PostConstruct;

/**
 * Orchestrates credential payload construction for all partner credential types.
 * <p>
 * Resolves partner policy from PMS, retrieves identity (in-process or HTTP), applies
 * MVEL filters and formatters, and delegates to type-specific providers
 * ({@link io.mosip.idrepository.credential.store.provider.impl.IdAuthProvider},
 * {@link io.mosip.idrepository.credential.store.provider.impl.QrCodeProvider},
 * {@link io.mosip.idrepository.credential.store.provider.impl.VerCredProvider}).
 * </p>
 *
 * @see io.mosip.idrepository.credential.store.service.CredentialStoreService
 */
@Component
public class CredentialProvider {

	/** JSON attribute key for photo in identity mapping. */
	private static final String PHOTO = "photo";

	/** Fallback MVEL mask function key when no attribute-specific function is configured. */
	private static final String DEFAULT = "default";

	/** Property path separator for identity attribute mask functions. */
	private static final String DOT = ".";

	/** Identity list-item key for the language code. */
	private static final String LANGUAGE = "language";

	/** Identity list-item key for the value. */
	private static final String VALUE = "value";

	/** Encrypts sharable attribute values with partner PIN when policy requires encryption. */
	@Autowired
	private EncryptionUtil encryptionUtil;

	/**
	 * Bounded I/O pool for parallel per-attribute PIN encrypt (independent keymanager RTTs).
	 * Falls back to the common pool when the bean is absent ({@link IdRepoIoExecutor#orCommonPool}).
	 */
	@Autowired(required = false)
	@Qualifier("idRepoIoExecutor")
	private Executor ioExecutor;

	/** Generates credential identifiers and shared credential-store helpers. */
	@Autowired
	private Utilities utilities;

	/** Resolves MVEL formatter/mask function names and credential attribute name lists. */
	@Autowired
	private Environment env;

	/** Serializes attribute values and loads identity mapping JSON at startup. */
	@Lazy
	@Autowired
	private ObjectMapper mapper;

	/** Parses and filters CBEFF biometric XML for credential issuance. */
	@Autowired
	private CbeffUtil cbeffutil;

	/** Retrieves or generates VID values when policy includes virtual ID attributes. */
	@Autowired
	private VIDUtil vidUtil;

	/**
	 * MVEL variable resolver chain for date/name/address formatters and masking functions.
	 * Bean name {@code varres} is defined in {@link io.mosip.idrepository.credential.store.config.MvelConfig}.
	 */
	@Autowired(required = true)
	@Qualifier("varres")
	private VariableResolverFactory functionFactory;

	/**
	 * Input date-of-birth format used when reformatting DOB for credentials.
	 * Config key: {@value io.mosip.idrepository.core.constant.IdRepoConstants#CREDENTIAL_SERVICE_DOB_FORMAT}.
	 */
	@Value("${" + IdRepoConstants.CREDENTIAL_SERVICE_DOB_FORMAT + "}")
	private String dobFormat;

	/**
	 * Default VID type when partner policy filter omits an explicit type.
	 * Config key: {@value io.mosip.idrepository.core.constant.IdRepoConstants#CREDENTIAL_SERVICE_DEFAULT_VID_TYPE}.
	 */
	@Value("${" + IdRepoConstants.CREDENTIAL_SERVICE_DEFAULT_VID_TYPE + ":" + IdRepoConstants.CREDENTIAL_SERVICE_DEFAULT_VID_TYPE_DEFAULT + "}")
	private String defaultVidType;

	/**
	 * ISO face conversion version for JPEG biometric credential output.
	 * Config key: {@value io.mosip.idrepository.core.constant.IdRepoConstants#CREDENTIAL_SERVICE_CONVERT_REQUEST_VERSION}.
	 */
	@Value("${" + IdRepoConstants.CREDENTIAL_SERVICE_CONVERT_REQUEST_VERSION + ":" + IdRepoConstants.CREDENTIAL_SERVICE_CONVERT_REQUEST_VERSION_DEFAULT + "}")
	private String convertRequestVer;

	private static final Logger LOGGER = IdRepoLogger.getLogger(CredentialProvider.class);

	/** Cached identity schema mapping loaded from {@link #identityMappingJson}. */
	private IdentityMapping identityMap;

	/**
	 * URL to MOSIP identity mapping JSON used for name/address attribute resolution.
	 * Config key: {@value io.mosip.idrepository.core.constant.IdRepoConstants#IDENTITY_MAPPING_JSON}.
	 */
	@Value("${" + IdRepoConstants.IDENTITY_MAPPING_JSON + "}")
	private String identityMappingJson;

	/**
	 * Loads identity mapping and date format into {@link IdentityIssuanceProfileBuilder} at startup.
	 *
	 * @throws IOException if the mapping URL cannot be read
	 */
	@PostConstruct
	private void getMapping() throws IOException {
		try (InputStream xsdBytes = new URL(identityMappingJson).openStream()) {
			IdentityMapping identityMapping = mapper.readValue(IOUtils.toString(xsdBytes, StandardCharsets.UTF_8),
					IdentityMapping.class);
			IdentityIssuanceProfileBuilder.setIdentityMapping(identityMapping);
		}
		IdentityIssuanceProfileBuilder.setDateFormat(EnvUtil.getIovDateFormat());
	}

	/**
	 * Builds the MOSIP credential JSON envelope from resolved sharable attributes.
	 * <p>
	 * Applies per-attribute PIN encryption when the partner policy or request flags
	 * {@code encrypt}, populates {@link JsonConstants#CREDENTIALSUBJECT}, and assigns
	 * a new credential identifier and issuance timestamp.
	 * </p>
	 *
	 * @param credentialServiceRequestDto issuance request (id, encryption key, encrypt flag)
	 * @param sharableAttributeMap        policy-resolved attribute values keyed by {@link AllowedKycDto}
	 * @return credential JSON wrapper with id, issuance date, and protected attribute list
	 * @throws CredentialFormatterException if serialization or encryption fails
	 */
	@SuppressWarnings("unchecked")
	public DataProviderResponse getFormattedCredentialData(CredentialServiceRequestDto credentialServiceRequestDto,
			Map<AllowedKycDto, Object> sharableAttributeMap) throws CredentialFormatterException {
		String requestId = credentialServiceRequestDto.getRequestId();
		DataProviderResponse dataProviderResponse = null;
		try {
			LOGGER.debug(IdRepoSecurityManager.getUser(), LoggerFileConstant.REQUEST_ID.toString(), requestId,
					"Formatting credential data");
			String pin = credentialServiceRequestDto.getEncryptionKey();
			List<String> protectedAttributes = new ArrayList<>();
			Map<String, Object> formattedMap = new HashMap<>();
			formattedMap.put(JsonConstants.ID, credentialServiceRequestDto.getId());

			Map<String, String> plainForEncrypt = new HashMap<>();
			for (Map.Entry<AllowedKycDto, Object> entry : sharableAttributeMap.entrySet()) {
				AllowedKycDto allowedKycDto = entry.getKey();
				String attributeName = allowedKycDto.getAttributeName();
				Object value = entry.getValue();
				String valueStr = value instanceof String ? value.toString() : mapper.writeValueAsString(value);
				formattedMap.put(attributeName, valueStr);
				if ((allowedKycDto.isEncrypted() || credentialServiceRequestDto.isEncrypt()) && !valueStr.isEmpty()) {
					plainForEncrypt.put(attributeName, valueStr);
					protectedAttributes.add(attributeName);
				}
			}
			encryptAttributesWithPinParallel(plainForEncrypt, pin, requestId, formattedMap);
			String credentialId = utilities.generateId();

			DateTimeFormatter format = DateTimeFormatter.ofPattern(EnvUtil.getDateTimePattern());
			LocalDateTime localdatetime = LocalDateTime
					.parse(DateUtils2.getUTCCurrentDateTimeString(EnvUtil.getDateTimePattern()), format);

			JSONObject json = new JSONObject();
			List<String> typeList = new ArrayList<>();
			typeList.add(EnvUtil.getCredServiceSchema());
			json.put(JsonConstants.ID, EnvUtil.getCredServiceFormatId() + credentialId);
			json.put(JsonConstants.TYPE, typeList);
			json.put(JsonConstants.ISSUER, EnvUtil.getCredServiceFormatIssuer());
			json.put(JsonConstants.ISSUANCEDATE, DateUtils2.formatToISOString(localdatetime));
			json.put(JsonConstants.ISSUEDTO, credentialServiceRequestDto.getIssuer());
			json.put(JsonConstants.CONSENT, "");
			json.put(JsonConstants.CREDENTIALSUBJECT, formattedMap);
			json.put(JsonConstants.PROTECTEDATTRIBUTES, protectedAttributes);
			dataProviderResponse = new DataProviderResponse();
			dataProviderResponse.setCredentialId(credentialId);
			dataProviderResponse.setIssuanceDate(localdatetime);
			dataProviderResponse.setJSON(json);
			LOGGER.debug(IdRepoSecurityManager.getUser(), LoggerFileConstant.REQUEST_ID.toString(), requestId,
					"end formatting credential data");
			return dataProviderResponse;
		} catch (JsonProcessingException | ApiNotAccessibleException | DataEncryptionFailureException e) {
			LOGGER.error(IdRepoSecurityManager.getUser(), LoggerFileConstant.REQUEST_ID.toString(), requestId,
					ExceptionUtils.getStackTrace(e));
			throw new CredentialFormatterException(e);
		}

	}

	/**
	 * Resolves demographic and biometric sharable attributes from identity and partner policy.
	 * <p>
	 * Attribute selection is fail-closed against the PMS allowlist:
	 * </p>
	 * <ul>
	 * <li>When the caller supplies {@code sharableAttributes}, only names present in the
	 * policy are kept (intersection). An empty policy never expands to the full request set.</li>
	 * <li>Name aliases ({@code name}/{@code fullName}) are added only when the policy already
	 * allows a name attribute.</li>
	 * <li>Photo aliases are added only when the policy already allows a photo attribute —
	 * requesting {@code photo} alone does not authorize biometric face share.</li>
	 * </ul>
	 * <p>
	 * After selection, applies masking and MVEL formatting, resolves VID when configured,
	 * and extracts CBEFF subsets (including best-two-fingers and JPEG face conversion).
	 * </p>
	 *
	 * @param idResponseDto                 decrypted identity response from ID Repository
	 * @param policyResponseDto             partner credential-type policy from PMS
	 * @param credentialServiceRequestDto   original issuance request (sharable attributes, additional data)
	 * @return map of policy attribute descriptors to formatted values ready for credential packaging
	 * @throws CredentialFormatterException if identity parsing, VID, or biometric filtering fails
	 */
	@SuppressWarnings("rawtypes")
	public Map<AllowedKycDto, Object> prepareSharableAttributes(IdResponseDTO idResponseDto,
			PartnerCredentialTypePolicyDto policyResponseDto, CredentialServiceRequestDto credentialServiceRequestDto)
			throws CredentialFormatterException {
		String requestId = credentialServiceRequestDto.getRequestId();

		try {
			LOGGER.debug(IdRepoSecurityManager.getUser(), LoggerFileConstant.REQUEST_ID.toString(), requestId,
					"Preparing demo and bio sharable attributes");
			Map<AllowedKycDto, Object> attributesMap = new HashMap<>();
			JSONObject identity = toJsonObject(idResponseDto.getResponse().getIdentity());

			final List<AllowedKycDto> sharableAttributeFromPolicy = Optional.ofNullable(policyResponseDto.getPolicies())
					.map(PolicyAttributesDto::getShareableAttributes).orElseGet(List::of);
			List<AllowedKycDto> sharableAttributeList = sharableAttributeFromPolicy;
			Set<AllowedKycDto> sharableAttributeDemographicKeySet = new HashSet<>();
			Set<AllowedKycDto> sharableAttributeBiometricKeySet = new HashSet<>();
			List<String> userRequestedAttributes = credentialServiceRequestDto.getSharableAttributes();
			Map<String, Object> additionalData = credentialServiceRequestDto.getAdditionalData();
			if (userRequestedAttributes != null && !userRequestedAttributes.isEmpty()) {
				/*
				 * Fail-closed intersection with the partner policy allowlist:
				 * - empty policy → share nothing (do not trust request attributes alone)
				 * - otherwise keep policy entries whose names the caller requested
				 * - name/photo aliases only when policy already allows that attribute class
				 */
				if (sharableAttributeFromPolicy.isEmpty()) {
					sharableAttributeList = new ArrayList<>();
				} else {
					List<AllowedKycDto> userSharableAttributeList = userRequestedAttributes.stream()
							.map(this::createAllowedKycDto).collect(Collectors.toList());
					sharableAttributeList = sharableAttributeList.stream()
							.filter(attrib -> userRequestedAttributes.contains(attrib.getAttributeName()))
							.collect(Collectors.toCollection(ArrayList<AllowedKycDto>::new));
					final List<AllowedKycDto> sharableAttributeListRef = sharableAttributeList;
					List<AllowedKycDto> intermediateList = userSharableAttributeList.stream().filter(attrib -> {
								boolean nameAllowed = isNameAttribute(attrib.getAttributeName())
										&& sharableAttributeFromPolicy.stream()
										.anyMatch(sharableAttrib -> isNameAttribute(sharableAttrib.getAttributeName()));
								boolean photoAllowed = isPhotoAttribute(attrib.getAttributeName())
										&& sharableAttributeFromPolicy.stream()
										.anyMatch(sharableAttrib -> isPhotoAttribute(sharableAttrib.getAttributeName()));
								return nameAllowed || photoAllowed;
							})
							.filter(attrib -> sharableAttributeListRef.stream().noneMatch(sharableAttrib -> attrib.getAttributeName().equals(sharableAttrib.getAttributeName())))
							.map(dto -> {
								Optional<AllowedKycDto> dtoFromPolicy =
										sharableAttributeFromPolicy.stream().filter(dto2 -> dto2.getAttributeName().equals(dto.getAttributeName())).findAny();
								return dtoFromPolicy.orElse(dto);
							})
							.collect(Collectors.toList());
					sharableAttributeList.addAll(intermediateList);
				}
			}
			if (userRequestedAttributes != null && !userRequestedAttributes.isEmpty()) {
				LOGGER.debug(IdRepoSecurityManager.getUser(), LoggerFileConstant.REQUEST_ID.toString(), requestId,
						"preparing sharable attributes from user requested if attributes available in policy");
				sharableAttributeList.forEach(dto -> {

					if (userRequestedAttributes.contains(dto.getAttributeName())) {
						if (dto.getGroup() == null) {

							sharableAttributeDemographicKeySet.add(dto);

						} else if (dto.getGroup().equalsIgnoreCase(CredentialConstants.CBEFF)) {
							sharableAttributeBiometricKeySet.add(dto);

						}
					}
				});

			} else {
				LOGGER.debug(IdRepoSecurityManager.getUser(), LoggerFileConstant.REQUEST_ID.toString(), requestId,
						"preparing  sharable attributes from policy");
				sharableAttributeList.forEach(dto -> {
					if (dto.getGroup() == null) {

						sharableAttributeDemographicKeySet.add(dto);

					} else if (dto.getGroup().equalsIgnoreCase(CredentialConstants.CBEFF)) {
						sharableAttributeBiometricKeySet.add(dto);

					}

				});
			}

			List<String> userReqMaskingAttributes = (List<String>) additionalData.get(CredentialConstants.MASKING_ATTRIBUTES);
			Map<String, Object> userReqFormatingAttributes = (Map<String, Object>) additionalData
					.get(CredentialConstants.FORMATTING_ATTRIBUTES);
			identityMap = IdentityIssuanceProfileBuilder.getIdentityMapping();

			// formatting and masking the data based on request
			for (AllowedKycDto key : sharableAttributeDemographicKeySet) {
				String attribute = key.getSource().get(0).getAttribute();
				if (IdRepoConstants.VERIFIED_ATTRIBUTES.equals(attribute)) {
					List<Map<String, Object>> metadata = idResponseDto.getResponse().getVerifiedAttributesMetadata();
					if (metadata != null && !metadata.isEmpty()) {
						attributesMap.put(key, metadata);
					}
					continue;
				}
				Object object = identity.get(attribute);
				Object formattedObject = object;

				if (object != null) {
					if (userReqMaskingAttributes != null && !userReqMaskingAttributes.isEmpty()
							&& userReqMaskingAttributes.contains(attribute)) {
						formattedObject = maskData(object.toString(), attribute);
					} else {
						Object formattedObjectVal = filterAndFormat(key, identity, userReqFormatingAttributes);
						if (formattedObjectVal != null) {
							formattedObject = formattedObjectVal;
						}
					}
					attributesMap.put(key, formattedObject);
				} else if (isNameAttribute(attribute)
						|| isFullAddressAttribute(attribute)) {
					formattedObject = filterAndFormat(key, identity, userReqFormatingAttributes);
					attributesMap.put(key, formattedObject);
				} else if (attribute.equalsIgnoreCase(CredentialConstants.ENCRYPTIONKEY)) {
					additionalData.put(key.getAttributeName(), credentialServiceRequestDto.getEncryptionKey());
				} else if (attribute.equalsIgnoreCase(CredentialConstants.VID)) {
					VidInfoDTO vidInfoDTO;
					VidResponseDTO vidResponseDTO;
					String vidType = key.getSource().get(0).getFilter().get(0).getType() == null ? defaultVidType
							: key.getSource().get(0).getFilter().get(0).getType();
					if (key.getFormat().equalsIgnoreCase(CredentialConstants.RETRIEVE)) {
						vidInfoDTO = vidUtil.getVIDData(identity.get("UIN").toString(), vidType, null, requestId);
						if (vidInfoDTO == null) {
							vidResponseDTO = vidUtil.generateVID(identity.get("UIN").toString(), vidType, requestId);
							vidInfoDTO = vidUtil.getVIDData(identity.get("UIN").toString(), vidType,
									vidResponseDTO.getVid(), requestId);
						}
					} else {
						vidResponseDTO = vidUtil.generateVID(identity.get("UIN").toString(), vidType, requestId);
						vidInfoDTO = vidUtil.getVIDData(identity.get("UIN").toString(), vidType,
								vidResponseDTO.getVid(), requestId);
					}
					attributesMap.put(key, vidInfoDTO.getVid());
					additionalData.put("ExpiryTimestamp", vidInfoDTO.getExpiryTimestamp().toString());
					additionalData.put("TransactionLimit", vidInfoDTO.getTransactionLimit());
				}
			}

			credentialServiceRequestDto.setAdditionalData(additionalData);
			String individualBiometricsValue = null;
			List<DocumentsDTO> documents = idResponseDto.getResponse().getDocuments();

			for (AllowedKycDto key : sharableAttributeBiometricKeySet) {
				String attribute = key.getSource().get(0).getAttribute();
				for (DocumentsDTO doc : documents) {
					if (doc.getCategory().equals(attribute)) {
						individualBiometricsValue = doc.getValue();
						break;
					}
				}
				if (individualBiometricsValue != null) {
					if ((key.getFormat() != null)
							&& CredentialConstants.BESTTWOFINGERS.equalsIgnoreCase(key.getFormat())) {
						List<BestFingerDto> bestFingerList = getBestTwoFingers(individualBiometricsValue, key);
						attributesMap.put(key, bestFingerList);
					}else if((key.getFormat() != null)
							&& CredentialConstants.JPEG.equalsIgnoreCase(key.getFormat())){
						byte[] imageBytes = filterBiometricBir(individualBiometricsValue, key);
						if(imageBytes!=null) {
							ConvertRequestDto convertRequestDto = new ConvertRequestDto();
							convertRequestDto.setVersion(convertRequestVer);
							convertRequestDto.setInputBytes(imageBytes);
							byte[] data = FaceDecoder.convertFaceISOToImageBytes(convertRequestDto);
							String encryptedImageString = StringUtils.newStringUtf8(Base64.encodeBase64(data, false));
							attributesMap.put(key, encryptedImageString);
						}
					} else {
						String cbeff = filterBiometric(individualBiometricsValue, key);
						attributesMap.put(key, cbeff);
					}
				}

			}
			LOGGER.debug(IdRepoSecurityManager.getUser(), LoggerFileConstant.REQUEST_ID.toString(), requestId,
					"end preparing demo and bio sharable attributes");
			return attributesMap;
		} catch (Exception e) {
			LOGGER.error(IdRepoSecurityManager.getUser(), LoggerFileConstant.REQUEST_ID.toString(), requestId,
					ExceptionUtils.getStackTrace(e));
			throw new CredentialFormatterException(e);
		}
	}

	private boolean isNameAttribute(String attrName) {
		return isAttributeInProperty(attrName, CREDENTIAL_NAME_ATTRIBUTE_NAMES, FULLNAME);
	}
	
	private boolean isFullAddressAttribute(String attrName) {
		return isAttributeInProperty(attrName, CREDENTIAL_ADDRESS_ATTRIBUTE_NAMES, FULLADDRESS);
	}
	
	/**
	 * PIN-encrypts many attributes concurrently (one keymanager RTT each) and writes ciphertext
	 * into {@code formattedMap}. Single-attribute calls stay synchronous to avoid pool overhead.
	 *
	 * @param plainForEncrypt attribute name → plaintext JSON/string to encrypt
	 * @param pin             partner encryption PIN
	 * @param requestId       credential request id (logging / KM correlation)
	 * @param formattedMap    output map updated in place with ciphertext
	 * @throws ApiNotAccessibleException      when keymanager is unreachable
	 * @throws DataEncryptionFailureException when PIN encrypt fails
	 */
	protected void encryptAttributesWithPinParallel(Map<String, String> plainForEncrypt, String pin, String requestId,
			Map<String, Object> formattedMap) throws ApiNotAccessibleException, DataEncryptionFailureException {
		if (plainForEncrypt == null || plainForEncrypt.isEmpty()) {
			return;
		}
		if (plainForEncrypt.size() == 1) {
			Map.Entry<String, String> only = plainForEncrypt.entrySet().iterator().next();
			formattedMap.put(only.getKey(),
					encryptionUtil.encryptDataWithPin(only.getKey(), only.getValue(), pin, requestId));
			return;
		}
		Executor executor = IdRepoIoExecutor.orCommonPool(ioExecutor);
		Map<String, String> encrypted = new ConcurrentHashMap<>(plainForEncrypt.size());
		List<CompletableFuture<Void>> futures = new ArrayList<>(plainForEncrypt.size());
		for (Map.Entry<String, String> entry : plainForEncrypt.entrySet()) {
			String attributeName = entry.getKey();
			String valueStr = entry.getValue();
			futures.add(CompletableFuture.runAsync(() -> {
				try {
					encrypted.put(attributeName,
							encryptionUtil.encryptDataWithPin(attributeName, valueStr, pin, requestId));
				} catch (ApiNotAccessibleException | DataEncryptionFailureException e) {
					throw new CompletionException(e);
				}
			}, executor));
		}
		try {
			CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
		} catch (CompletionException e) {
			Throwable cause = e.getCause() != null ? e.getCause() : e;
			if (cause instanceof ApiNotAccessibleException api) {
				throw api;
			}
			if (cause instanceof DataEncryptionFailureException de) {
				throw de;
			}
			throw new DataEncryptionFailureException(cause);
		}
		formattedMap.putAll(encrypted);
	}

	/**
	 * @param attrName identity / request attribute name
	 * @return {@code true} when {@code attrName} is configured as a photo/face attribute
	 */
	private boolean isPhotoAttribute(String attrName) {
		return isAttributeInProperty(attrName, CREDENTIAL_PHOTO_ATTRIBUTE_NAMES, PHOTO);
	}

	/**
	 * Case-insensitive membership check against a comma-separated config property.
	 * <p>
	 * Uses {@code defaultValue} when the property is absent so photo/name/address aliases
	 * still resolve in environments that omit the optional keys.
	 * </p>
	 *
	 * @param attrName     candidate attribute name from request or policy
	 * @param propName     Spring property key listing allowed aliases
	 * @param defaultValue fallback CSV used when {@code propName} is unset
	 * @return {@code true} if {@code attrName} matches an entry in the property (or default)
	 */
	private boolean isAttributeInProperty(String attrName, String propName, String defaultValue) {
		return Stream.of(env.getProperty(propName, defaultValue).split(","))
				.map(String::trim)
				.filter(s -> !s.isEmpty())
				.anyMatch(attrName::equalsIgnoreCase);
	}

	private AllowedKycDto createAllowedKycDto(String attrName) {
		AllowedKycDto allowedKycDto = new AllowedKycDto();
		allowedKycDto.setAttributeName(attrName);
		Source source = new Source();
		if (isPhotoAttribute(attrName)) {
			allowedKycDto.setGroup(CredentialConstants.CBEFF);
			source.setAttribute(CredentialConstants.INDIVIDUAL_BIOMETRICS);
			Filter filter = new Filter();
			filter.setType(BiometricType.FACE.value());
			source.setFilter(List.of(filter));
		} else {
			source.setAttribute(attrName);
		}
		allowedKycDto.setSource(List.of(source));
		return allowedKycDto;
	}

	private List<BestFingerDto> getBestTwoFingers(String individualBiometricsValue, AllowedKycDto key)
			throws Exception {
		List<BestFingerDto> bestFingerList = new ArrayList<>();
		Map<String, Long> subTypeScoreMap = new HashMap<>();
		Source source = key.getSource().get(0);

		List<Filter> filterList = source.getFilter();

		Map<String, List<String>> typeAndSubTypeMap = new HashMap<>();
		filterList.forEach(filter -> {
			if (filter.getSubType() != null && !filter.getSubType().isEmpty()) {
				typeAndSubTypeMap.put(filter.getType(), filter.getSubType());
			} else {
				typeAndSubTypeMap.put(filter.getType(), null);
			}
		});

		List<BIR> birList = cbeffutil.getBIRDataFromXML(CryptoUtil.decodeURLSafeBase64(individualBiometricsValue));

		for (BIR bir : birList) {
			BDBInfo bdbInfo = bir.getBdbInfo();
			String type = bdbInfo.getType().get(0).value();
			if (typeAndSubTypeMap.containsKey(type) && typeAndSubTypeMap.get(type) == null) {

				List<String> bdbSubTypeList = bdbInfo.getSubtype();
				String subType;
				if (bdbSubTypeList != null) {
					subType = getSubType(bdbSubTypeList);
					subTypeScoreMap.put(subType, bdbInfo.getQuality().getScore());
				}

			} else if (typeAndSubTypeMap.containsKey(type) && typeAndSubTypeMap.get(type) != null) {
				List<String> subTypeList = typeAndSubTypeMap.get(type);
				List<String> bdbSubTypeList = bdbInfo.getSubtype();
				String subType;
				if (bdbSubTypeList != null) {
					subType = getSubType(bdbSubTypeList);
					if (subTypeList.contains(subType)) {
						subTypeScoreMap.put(subType, bdbInfo.getQuality().getScore());

					}
				}
			}
		}
		if (!subTypeScoreMap.isEmpty()) {
			if (subTypeScoreMap.size() == 1) {
				String firstBestFinger = Collections.max(subTypeScoreMap.entrySet(), Map.Entry.comparingByValue())
						.getKey();
				bestFingerList.add(new BestFingerDto(firstBestFinger, 1));
			} else {
				String firstBestFinger = Collections.max(subTypeScoreMap.entrySet(), Map.Entry.comparingByValue())
						.getKey();
				subTypeScoreMap.remove(firstBestFinger);
				String secondBestFinger = Collections.max(subTypeScoreMap.entrySet(), Map.Entry.comparingByValue())
						.getKey();
				bestFingerList.add(new BestFingerDto(firstBestFinger, 1));
				bestFingerList.add(new BestFingerDto(secondBestFinger, 2));
			}

		}

		return bestFingerList;
	}

	/**
	 * Builds a CBEFF finger sub-type label from BDB subtype list (one or two segments).
	 *
	 * @param bdbSubTypeList CBEFF subtype components
	 * @return combined sub-type string or {@code null}
	 */
	protected String getSubType(List<String> bdbSubTypeList) {
		String subType = null;
		if (Objects.nonNull(bdbSubTypeList) && !bdbSubTypeList.isEmpty()) {
			if (bdbSubTypeList.size() == 1) {
				subType = bdbSubTypeList.get(0);
			} else {
				subType = bdbSubTypeList.get(0) + " " + bdbSubTypeList.get(1);
			}
		}
		return subType;
	}

	private void getName(JSONObject identity, String attribute, Map<String, Map<String, String>> languageMap) {

		JSONArray node = JsonUtil.getJSONArray(identity, attribute);
		if (node != null) {
			JsonValue[] jsonValues = JsonUtil.mapJsonNodeToJavaObject(JsonValue.class, node);
			for (JsonValue jsonValue : jsonValues) {
				Map<String, String> nameMap;
				String lang = jsonValue.getLanguage();
				if (languageMap.containsKey(lang)) {
					nameMap = languageMap.get(lang);
				} else {
					nameMap = new HashMap<>();
				}
				nameMap.put(attribute, jsonValue.getValue());
				languageMap.put(lang, nameMap);
			}
		}
	}

	private String filterBiometric(String individualBiometricsValue, AllowedKycDto key) throws Exception {

		Source source = key.getSource().get(0);

		List<Filter> filterList = source.getFilter();
		if (filterList != null && !filterList.isEmpty()) {
			Map<String, List<String>> typeAndSubTypeMap = new HashMap<>();
			filterList.forEach(filter -> {
				if (filter.getSubType() != null && !filter.getSubType().isEmpty()) {
					typeAndSubTypeMap.put(filter.getType(), filter.getSubType());
				} else {
					typeAndSubTypeMap.put(filter.getType(), null);
				}
			});

			List<BIR> birList = cbeffutil.getBIRDataFromXML(CryptoUtil.decodeURLSafeBase64(individualBiometricsValue));

			List<BIR> filteredBIRList = new ArrayList<>();
			for (BIR bir : birList) {
				BDBInfo bdbInfo = bir.getBdbInfo();
				String type = bdbInfo.getType().get(0).value();
				if (typeAndSubTypeMap.containsKey(type) && typeAndSubTypeMap.get(type) == null) {
					filteredBIRList.add(bir);
				} else if (typeAndSubTypeMap.containsKey(type) && typeAndSubTypeMap.get(type) != null) {
					List<String> subTypeList = typeAndSubTypeMap.get(type);
					List<String> bdbSubTypeList = bdbInfo.getSubtype();
					String subType;
					subType = getSubType(bdbSubTypeList);
					if (subTypeList.contains(subType)) {
						filteredBIRList.add(bir);
					}
				}
			}
			if (!filteredBIRList.isEmpty()) {
				byte[] cBEFFByte = cbeffutil.createXML(filteredBIRList);
				return CryptoUtil.encodeToURLSafeBase64(cBEFFByte);

			} else {
				return individualBiometricsValue;
			}
		} else {
			return individualBiometricsValue;
		}

	}

	private byte[] filterBiometricBir(String individualBiometricsValue, AllowedKycDto key) throws Exception {

		Source source = key.getSource().get(0);
		List<Filter> filterList = source.getFilter();
		if (filterList != null && !filterList.isEmpty()) {
			Map<String, List<String>> typeAndSubTypeMap = new HashMap<>();
			filterList.forEach(filter -> {
				if (filter.getSubType() != null && !filter.getSubType().isEmpty()) {
					typeAndSubTypeMap.put(filter.getType(), filter.getSubType());
				} else {
					typeAndSubTypeMap.put(filter.getType(), null);
				}
			});

			List<BIR> birList = cbeffutil.getBIRDataFromXML(CryptoUtil.decodeURLSafeBase64(individualBiometricsValue));

			for (BIR bir : birList) {
				BDBInfo bdbInfo = bir.getBdbInfo();
				String type = bdbInfo.getType().get(0).value();
				if (typeAndSubTypeMap.containsKey(type) && typeAndSubTypeMap.get(type) == null) {
					return bir.getBdb();
				} else if (typeAndSubTypeMap.containsKey(type) && typeAndSubTypeMap.get(type) != null) {
					List<String> subTypeList = typeAndSubTypeMap.get(type);
					List<String> bdbSubTypeList = bdbInfo.getSubtype();
					String subType;
					subType = getSubType(bdbSubTypeList);
					if (subTypeList.contains(subType)) {
						return bir.getBdb();
					}
				}
			}

		}
		return null;
	}

	/**
	 * Applies user-requested masking or MVEL formatting to a demographic attribute.
	 *
	 * @param key                        policy attribute descriptor
	 * @param identity                   decrypted identity JSON
	 * @param userReqFormatingAttributes optional per-attribute format overrides from request
	 * @return formatted value or {@code null} when attribute is absent
	 * @throws Exception if MVEL formatting fails
	 */
	private Object filterAndFormat(AllowedKycDto key, JSONObject identity,
								   Map<String, Object> userReqFormatingAttributes) throws Exception {
		Object formattedObject = null;
		Source source = key.getSource().get(0);
		String attribute = source.getAttribute();
		String userSpecifiedAttributeFormat = userReqFormatingAttributes == null? null : (String) userReqFormatingAttributes.get(attribute);
		String attributeFormat = userSpecifiedAttributeFormat != null ? userSpecifiedAttributeFormat
				: key.getFormat();

		if (attribute.equals(CredentialConstants.DATEOFBIRTH)) {
			if(attributeFormat!=null) {
				formattedObject = formatDate(identity.get(CredentialConstants.DATEOFBIRTH), attributeFormat);
			}
		} else if (isNameAttribute(attribute)) {
			List<String> identityAttributesList = attributeFormat==null?List.of():Arrays.asList(attributeFormat.split(","));
			formattedObject = formatData(identity, CredentialConstants.NAME, identityAttributesList, source.getFilter());
		}else if (isFullAddressAttribute(attribute) ) {
			List<String> identityAttributesList = attributeFormat==null?List.of():Arrays.asList(attributeFormat.split(","));
			formattedObject = formatData(identity, FULLADDRESS, identityAttributesList, source.getFilter());
		} else if (identity.get(attribute) instanceof List) {
			List<?> values = (List<?>) identity.get(attribute);
			// Array handles such as email: [{value, tags}] carry no language. Send them
			// value-only (no "language" key, tags dropped) so IDA reads them like a
			// plain-string attribute, and every value is kept.
			formattedObject = isLanguageNeutralList(values)
					? toValueOnlyArray(values)
					: formatData(identity, attribute, List.of(), source.getFilter());
		}
		return formattedObject;
	}

	/**
	 * Checks whether a list attribute has no language on any item, as with array
	 * handles ({@code [{value, tags}]}).
	 *
	 * @param values list value of an identity attribute
	 * @return {@code true} when every item is a map with no (or a null) {@code language}
	 */
	private static boolean isLanguageNeutralList(List<?> values) {
		if (values == null || values.isEmpty()) {
			return false;
		}
		for (Object item : values) {
			if (!(item instanceof Map) || ((Map<?, ?>) item).get(LANGUAGE) != null) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Builds {@code [{"value": v1}, {"value": v2}, ...]} from a language-neutral list,
	 * keeping every non-blank value in order. A {@code language} key is not written,
	 * because IDA would store a null language as the string {@code "null"}.
	 *
	 * @param values language-neutral list value of an identity attribute
	 * @return value-only JSON array
	 */
	@SuppressWarnings("unchecked")
	private static JSONArray toValueOnlyArray(List<?> values) {
		JSONArray array = new JSONArray();
		for (Object item : values) {
			Object value = ((Map<?, ?>) item).get(VALUE);
			if (value != null && !String.valueOf(value).isBlank()) {
				JSONObject entry = new JSONObject();
				entry.put(VALUE, String.valueOf(value));
				array.add(entry);
			}
		}
		return array;
	}

	/**
	 * @param format   the name and address attributes
	 * @param identity
	 * @param filter
	 * @return
	 * @throws Exception
	 */
	private JSONArray formatData(JSONObject identity, String formatAttrName, List<String> identityAttributesList, List<Filter> filter)
			throws Exception {
		String formattedData = "";
		if (identityAttributesList == null || identityAttributesList.isEmpty()) {
			if (formatAttrName.equals(CredentialConstants.NAME)) {
				identityAttributesList = getNameAttributes();
			} else if (formatAttrName.equals(CredentialConstants.FULLADDRESS)) {
				identityAttributesList = getAddressAttributes();
			} else {
				identityAttributesList = List.of(formatAttrName);
			}
		}
		Map<String, Map<String, String>> languageMap = new HashMap<>();
		JSONArray array = new JSONArray();
		LOGGER.debug("name attributes:  ");
		for (String identityAttr : identityAttributesList) {
			Object identityObj = identity.get(identityAttr);
			if (identityObj != null && identityObj instanceof List) {
				getIdentityAttributeForList(identity, identityAttr, languageMap);
			} else if (identityObj != null && identityObj instanceof String) {
				getIdentityAttribute(identity, identityAttr, languageMap);
			}
		}
		Set<String> filteredLanguages =filter==null|| filter.isEmpty()?Set.of():filter.stream().map(filterEntry ->
				filterEntry.getLanguage()).filter(lang -> lang!=null).collect(Collectors.toSet());

		for (Entry<String, Map<String, String>> languageSpecificEntry : languageMap.entrySet()) {
			Map<String, String> langSpecificIdentity = new HashMap<>();
			String lang = languageSpecificEntry.getKey();
			// if the language filter is present allow only that filter language otherwise return all languages.
			if(!filteredLanguages.isEmpty() && !filteredLanguages.contains(lang)){
				continue;
			}
			List<String> formatDataList = new ArrayList<>();
			Map<String, String> languageSpecificValues = languageSpecificEntry.getValue();
			for (String identityAttr : identityAttributesList) {
				if (identityAttr != null && languageSpecificValues.get(identityAttr) != null) {
					formatDataList.add(languageSpecificValues.get(identityAttr));
				}
			}
			if (formatAttrName.equals(CredentialConstants.NAME)) {
				formattedData = formatName(formatDataList);
			}
			else if (formatAttrName.equals(CredentialConstants.FULLADDRESS)) {
				formattedData = formatAddress(formatDataList);
			}
			else{
				formattedData = formatName(formatDataList);
			}
			langSpecificIdentity.put("language", lang);
			langSpecificIdentity.put("value", formattedData);
			JSONObject jsonObject = new JSONObject(langSpecificIdentity);
			array.add(jsonObject);
		}
		return array;
	}

	/**
	 * get the address data from identity json file
	 * 
	 * @return
	 * @throws Exception
	 */
	private List<String> getAddressAttributes() throws Exception {
		List<String> addressAttributes = identityMap.getIdentity().getFullAddress().getValueList();
		return addressAttributes;
	}

	/**
	 * get the name data from identity json file
	 * 
	 * @return
	 * @throws Exception
	 */
	private List<String> getNameAttributes() throws Exception {
		List<String> nameAttributes = identityMap.getIdentity().getName().getValueList();
		return nameAttributes;
	}

	/**
	 * get the identity attribute based on requested data
	 * 
	 * @param identity
	 * @param attribute
	 * @param languageMap
	 */
	private void getIdentityAttribute(JSONObject identity, String attribute,
			Map<String, Map<String, String>> languageMap) {
		if (identity.get(attribute) == null) {
			return;
		}
		String jsonValue = (String) identity.get(attribute);
		Map<String, String> nameMap;
		String lang = CredentialConstants.LANGUAGE;
		if (languageMap.containsKey(lang)) {
			nameMap = languageMap.get(lang);
		} else {
			nameMap = new HashMap<>();
		}
		nameMap.put(attribute, jsonValue);
		languageMap.put(lang, nameMap);
	}

	/**
	 * get the identity attributes list based on requested data
	 * 
	 * @param identity
	 * @param attribute
	 * @param languageMap
	 */
	private void getIdentityAttributeForList(JSONObject identity, String attribute,
			Map<String, Map<String, String>> languageMap) {
		if (identity.get(attribute) == null) {
			return;
		}
		JSONArray node = JsonUtil.getJSONArray(identity, attribute);
		if (node != null) {
			JsonValue[] jsonValues = JsonUtil.mapJsonNodeToJavaObject(JsonValue.class, node);
			for (JsonValue jsonValue : jsonValues) {
				Map<String, String> nameMap;
				String lang = jsonValue.getLanguage();
				if (languageMap.containsKey(lang)) {
					nameMap = languageMap.get(lang);
				} else {
					nameMap = new HashMap<>();
				}
				nameMap.put(attribute, jsonValue.getValue());
				languageMap.put(lang, nameMap);
			}
		}
	}

	/**
	 * format the date based on user requested data format
	 * 
	 * @param object
	 * @param format
	 * @return
	 */
	private Object formatDate(Object object, String format) {
		Map<String, String> context = new HashMap<>();
		context.put("value", String.valueOf(object));
		context.put("inputformat", dobFormat);
		context.put("outputformat", format);
		VariableResolverFactory myVarFactory = new MapVariableResolverFactory(context);
		myVarFactory.setNextFactory(functionFactory);
		Serializable serializable = MVEL.compileExpression("convertDateFormat(value, inputformat, outputformat);");
		return MVEL.executeExpression(serializable, context, myVarFactory, String.class);
	}

	/**
	 * format the name attribute
	 * 
	 * @param name
	 * @return
	 */
	private String formatName(List<String> names) {
		Map<String, List<String>> context = new HashMap<>();
		context.put("names", names);
		VariableResolverFactory myVarFactory = new MapVariableResolverFactory(context);
		myVarFactory.setNextFactory(functionFactory);
		Serializable serializable = MVEL.compileExpression(env.getProperty(NAME_FORMAT_FUNCTION) + "(names);");
		return MVEL.executeExpression(serializable, context, myVarFactory, String.class);
	}

	/**
	 * format the address attribute
	 * 
	 * @param addressLines
	 * @return
	 */
	private String formatAddress(List<String> addressLines) {
		Map<String, List<String>> context = new HashMap<>();
		context.put("addressLines", addressLines);
		VariableResolverFactory myVarFactory = new MapVariableResolverFactory(context);
		myVarFactory.setNextFactory(functionFactory);
		Serializable serializable = MVEL
				.compileExpression(env.getProperty(ADDRESS_FORMAT_FUNCTION) + "(addressLines);");
		return MVEL.executeExpression(serializable, context, myVarFactory, String.class);
	}

	/**
	 * masking the UIN,VID,Phone and email attribtute's
	 * 
	 * @param maskData
	 * @return
	 */
	private String maskData(String maskData, String attributeName) {
		LOGGER.debug("Enter into maskData format");
		Map<String, String> context = new HashMap<>();
		context.put("maskData", maskData);
		VariableResolverFactory myVarFactory = new MapVariableResolverFactory(context);
		myVarFactory.setNextFactory(functionFactory);
		String attributeSpecificMaskFunction = env.getProperty(IDENTITY_ATTRIBUTES + DOT + attributeName);
		String maskFunction = attributeSpecificMaskFunction == null
				? env.getProperty(IDENTITY_ATTRIBUTES + DOT + DEFAULT)
				: attributeSpecificMaskFunction;
		Serializable serializable = MVEL.compileExpression(maskFunction + "(maskData);");
		return MVEL.executeExpression(serializable, context, myVarFactory, String.class);
	}

	@SuppressWarnings("unchecked")
	private JSONObject toJsonObject(Object value) {
		if (value instanceof Map) {
			return new JSONObject((Map) value);
		}
		return new JSONObject(mapper.convertValue(value, Map.class));
	}
}
