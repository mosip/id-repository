package io.mosip.testrig.apirig.idrepo.utils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.ws.rs.core.MediaType;

import org.apache.log4j.Level;
import org.apache.log4j.Logger;
import org.json.JSONArray;
import org.json.JSONObject;
import org.testng.SkipException;

import io.mosip.testrig.apirig.dbaccess.DBManager;
import io.mosip.testrig.apirig.dto.OutputValidationDto;
import io.mosip.testrig.apirig.dto.TestCaseDTO;
import io.mosip.testrig.apirig.testrunner.JsonPrecondtion;
import io.mosip.testrig.apirig.utils.AdminTestUtil;
import io.mosip.testrig.apirig.utils.ConfigManager;
import io.mosip.testrig.apirig.utils.GlobalConstants;
import io.mosip.testrig.apirig.utils.KernelAuthentication;
import io.mosip.testrig.apirig.utils.RestClient;
import io.mosip.testrig.apirig.utils.SkipTestCaseHandler;
import io.restassured.response.Response;

/**
 * ID Repository helpers shared by every test script in
 * {@code io.mosip.testrig.apirig.idrepo.testscripts}.
 * <p>
 * Extends the apitest-commons {@link AdminTestUtil}, so scripts inherit the REST helpers, template
 * rendering and the {@code $ID:...$} cache, and adds idrepo-specific behaviour:
 * <ul>
 * <li>{@link #isTestCaseValidForExecution(TestCaseDTO)}: one gate that decides whether a YAML case
 * runs in the current environment (run scope, known-issue list, IdSchema capabilities).</li>
 * <li>Run-scoped registration-id placeholders ({@code $RIDEXT$}, {@code $RIDV2NEW$}, ...) resolved by
 * {@link #inputStringKeyWordHandeler(String, String)}.</li>
 * <li>Schema queries (handles, required and optional fields) that keep YAML cases independent of
 * country-specific field names.</li>
 * <li>Post-run DB cleanup and request-body fix-ups such as
 * {@link #ensureDemographicDocumentsInRequest(String)}.</li>
 * </ul>
 */
public class IdRepoUtil extends AdminTestUtil {

	private static final Logger logger = Logger.getLogger(IdRepoUtil.class);
	public static String genRidExt = "23456" + generateRandomNumberString(10);

	// RIDs another test case/file must resolve to the same value later (cross-file lookup).
	public static String genRidV2New = "45671" + generateRandomNumberString(10);
	public static String genRidV2NewExplicit = "45672" + generateRandomNumberString(10);
	public static String genRidV2UpdateA = "45673" + generateRandomNumberString(10);
	public static String genRidV2Lost = "45675" + generateRandomNumberString(10);
	public static String genRidV2Ext = "45680" + generateRandomNumberString(10);
	public static String genRidV2LostNoUin = "45676" + generateRandomNumberString(10);
	// Older/latest RIDs published in turn on one UIN, so the older one becomes history-only.
	public static String genRidV2Old = "45677" + generateRandomNumberString(10);
	public static String genRidV2Latest = "45678" + generateRandomNumberString(10);
	// LOST draft stamped before any update, i.e. while uinData is still null.
	public static String genRidV2LostStampFirst = "45679" + generateRandomNumberString(10);
	// UPDATE draft that is only ever discarded, to prove discard leaves the live identity intact.
	public static String genRidV2DiscardUpdate = "45681" + generateRandomNumberString(10);
	// NEW and stamped-LOST drafts discarded before publish, then re-created (reprocess).
	public static String genRidV2NewReprocess = "45682" + generateRandomNumberString(10);
	public static String genRidV2LostRestamp = "45683" + generateRandomNumberString(10);
	// LOST draft whose only update carries no identity.
	public static String genRidV2LostNoIdentity = "45684" + generateRandomNumberString(10);

	// Shared token for RIDs used once, never looked up elsewhere - resolved fresh per call, not cached.
	public static final String RIDV2FRESH_TOKEN = "$RIDV2FRESH$";

	private static String freshRidV2() {
		return "45674" + generateRandomNumberString(10);
	}

	// Valid-format UIN from the UIN generator that no identity uses yet - resolved fresh per call.
	public static final String UNUSED_UIN_TOKEN = "$UNUSEDUIN$";

	private static String unusedUin() {
		// Same call and role AddIdentity uses for $UIN$
		return JsonPrecondtion.getValueFromJson(
				RestClient.getRequestWithCookie(ApplnURI + "/v1/idgenerator/uin", MediaType.APPLICATION_JSON,
						MediaType.APPLICATION_JSON, GlobalConstants.AUTHORIZATION,
						new KernelAuthentication().getTokenByRole("testrig"))
						.asString(),
				"response.uin");
	}

	// Fixed-value token lookup; add an entry only if it's genuinely reused across test cases.
	private static final Map<String, String> RID_TOKENS = new LinkedHashMap<>();
	static {
		RID_TOKENS.put("$RIDEXT$", genRidExt);
		RID_TOKENS.put("$RIDV2NEW$", genRidV2New);
		RID_TOKENS.put("$RIDV2NEWEXPLICIT$", genRidV2NewExplicit);
		RID_TOKENS.put("$RIDV2UPDATEA$", genRidV2UpdateA);
		RID_TOKENS.put("$RIDV2LOST$", genRidV2Lost);
		RID_TOKENS.put("$RIDV2EXT$", genRidV2Ext);
		RID_TOKENS.put("$RIDV2LOSTNOUIN$", genRidV2LostNoUin);
		RID_TOKENS.put("$RIDV2OLD$", genRidV2Old);
		RID_TOKENS.put("$RIDV2LATEST$", genRidV2Latest);
		RID_TOKENS.put("$RIDV2LOSTSTAMPFIRST$", genRidV2LostStampFirst);
		RID_TOKENS.put("$RIDV2DISCARDUPDATE$", genRidV2DiscardUpdate);
		RID_TOKENS.put("$RIDV2NEWREPROCESS$", genRidV2NewReprocess);
		RID_TOKENS.put("$RIDV2LOSTRESTAMP$", genRidV2LostRestamp);
		RID_TOKENS.put("$RIDV2LOSTNOIDENTITY$", genRidV2LostNoIdentity);
	}

	public static List<String> testCasesInRunScope = new ArrayList<>();
	
	public static void setLogLevel() {
		if (IdRepoConfigManager.IsDebugEnabled())
			logger.setLevel(Level.ALL);
		else
			logger.setLevel(Level.ERROR);
	}
	
	public static String isTestCaseValidForExecution(TestCaseDTO testCaseDTO) {
		String testCaseName = testCaseDTO.getTestCaseName();
		currentTestCaseName = testCaseName;

		int indexof = testCaseName.indexOf("_");
		String modifiedTestCaseName = testCaseName.substring(indexof + 1);

		addTestCaseDetailsToMap(modifiedTestCaseName, testCaseDTO.getUniqueIdentifier());
		
		if (!testCasesInRunScope.isEmpty()
				&& testCasesInRunScope.contains(testCaseDTO.getUniqueIdentifier()) == false) {
			throw new SkipException(GlobalConstants.NOT_IN_RUN_SCOPE_MESSAGE);
		}
		
		// Handle extra workflow dependencies
		if (testCaseDTO != null && testCaseDTO.getAdditionalDependencies() != null
				&& AdminTestUtil.generateDependency == true) {
			addAdditionalDependencies(testCaseDTO);
		}

		if (SkipTestCaseHandler.isTestCaseInSkippedList(testCaseName)) {
			throw new SkipException(GlobalConstants.KNOWN_ISSUES);
		}

		// FEATURE_NOT_SUPPORTED_MESSAGE routes these schema-conditional skips to EmailableReport's Ignored bucket
		if (testCaseDTO.getRequiredSchemaFields() != null && testCaseDTO.getRequiredSchemaFields().length > 0) {
			for (String field : testCaseDTO.getRequiredSchemaFields()) {
				String trimmed = field.trim();
				if (globalRequiredFields == null || !isElementPresent(globalRequiredFields, trimmed)) {
					throw new SkipException("Schema field '" + trimmed + "' not present in current IdSchema — "
							+ GlobalConstants.FEATURE_NOT_SUPPORTED_MESSAGE);
				}
			}
		}

		// Skip-only handle gate: skip a test whose listed field isn't a handle in the live schema.
		if (testCaseDTO.getRequiredHandleFields() != null && testCaseDTO.getRequiredHandleFields().length > 0) {
			JSONObject identityProps = AdminTestUtil.getIdentitySchemaProperties();
			for (String field : testCaseDTO.getRequiredHandleFields()) {
				String trimmed = field.trim();
				if (!isFieldHandleCapable(identityProps, trimmed)) {
					throw new SkipException("Schema field '" + trimmed + "' is not a handle in the current IdSchema — "
							+ GlobalConstants.FEATURE_NOT_SUPPORTED_MESSAGE);
				}
			}
		}

		// Schema-capability skips for the generic (field-name-agnostic) handle scenarios
		if (testCaseName.contains("_missingRequiredHandle") && !schemaHasRequiredHandle()) {
			throw new SkipException(
					"No required handle field in the current IdSchema — " + GlobalConstants.FEATURE_NOT_SUPPORTED_MESSAGE);
		}
		if (testCaseName.contains("_invalidStringHandleValue") && !schemaHasHandleOfType("string")) {
			throw new SkipException(
					"No string-typed handle in the current IdSchema — " + GlobalConstants.FEATURE_NOT_SUPPORTED_MESSAGE);
		}
		if (testCaseName.contains("_invalidArrayHandleValue") && !schemaHasHandleOfType("array")) {
			throw new SkipException(
					"No array-typed handle in the current IdSchema — " + GlobalConstants.FEATURE_NOT_SUPPORTED_MESSAGE);
		}
		if (testCaseName.contains("_appendUntaggedValuesToArrayHandle") && !schemaHasHandleOfType("array")) {
			throw new SkipException(
					"No array-typed handle in the current IdSchema — " + GlobalConstants.FEATURE_NOT_SUPPORTED_MESSAGE);
		}
		if (testCaseName.contains("_extraNonSchemaField") && schemaAllowsAdditionalProperties()) {
			throw new SkipException("Schema permits additional properties, unknown-field rejection not applicable — "
					+ GlobalConstants.FEATURE_NOT_SUPPORTED_MESSAGE);
		}
		if (testCaseName.contains("_optionalFieldNotInAdd") && !schemaHasOptionalClaimableField()) {
			throw new SkipException("No optional (non-required) claimable field in the current IdSchema — "
					+ GlobalConstants.FEATURE_NOT_SUPPORTED_MESSAGE);
		}

		JSONArray dobArray = null;
		JSONArray emailArray = null;
		String dobActuator = getValueFromAuthActuator("json-property", "dob");
		String emailActuator = getValueFromAuthActuator("json-property", "emailId");
		if (dobActuator != null && !dobActuator.isBlank()) {
			dobArray = new JSONArray(dobActuator);
		}
		if (emailActuator != null && !emailActuator.isBlank()) {
			emailArray = new JSONArray(emailActuator);
		}
		String dob = (dobArray != null && dobArray.length() > 0) ? dobArray.getString(0) : "dateOfBirth";
		String email = (emailArray != null && emailArray.length() > 0) ? emailArray.getString(0) : "email";

		if (testCaseName.startsWith("IdRepository_") && testCaseName.contains("DOB")
				&& (!isElementPresent(globalRequiredFields, dob))) {
			throw new SkipException(GlobalConstants.FEATURE_NOT_SUPPORTED_MESSAGE);
		}

		// Case-insensitive: V1 names use "_handle" (lowercase), V2 names use camelCase ("ArrayHandle", "SelectedHandles").
		if (testCaseName.startsWith("IdRepository_") && testCaseName.toLowerCase().contains("handle")
				&& !schemaHasAnyHandle()) {
			throw new SkipException(GlobalConstants.FEATURE_NOT_SUPPORTED_MESSAGE);
		}


		if (testCaseName.startsWith("IdRepository_") && testCaseName.contains("Email")
				&& (!isElementPresent(globalRequiredFields, email))) {
			throw new SkipException(GlobalConstants.FEATURE_NOT_SUPPORTED_MESSAGE);
		}

		else if (testCaseName.startsWith("IdRepository_") && testCaseName.contains("Invalid_BioVal")
				&& (ConfigManager.isInServiceNotDeployedList(GlobalConstants.ADMIN))) {
			throw new SkipException(GlobalConstants.FEATURE_NOT_SUPPORTED_MESSAGE);
		}

		return testCaseName;
	}

	/** True when the named field exists in the schema and is declared "handle": true (case-insensitive). */
	private static boolean isFieldHandleCapable(JSONObject identityProps, String fieldName) {
		for (String key : identityProps.keySet()) {
			if (key.equalsIgnoreCase(fieldName)) {
				return identityProps.getJSONObject(key).optBoolean("handle", false);
			}
		}
		return false;
	}

	public static void dbCleanUp() {
		runCleanup("keymgr", () -> DBManager.executeDBQueries(IdRepoConfigManager.getKMDbUrl(),
				IdRepoConfigManager.getKMDbUser(), IdRepoConfigManager.getKMDbPass(),
				IdRepoConfigManager.getKMDbSchema(),
				getGlobalResourcePath() + "/" + "config/keyManagerCertDataDeleteQueries.txt"));
		runCleanup("ida", () -> DBManager.executeDBQueries(IdRepoConfigManager.getIdaDbUrl(),
				IdRepoConfigManager.getIdaDbUser(), IdRepoConfigManager.getPMSDbPass(),
				IdRepoConfigManager.getIdaDbSchema(),
				getGlobalResourcePath() + "/" + "config/idaCertDataDeleteQueries.txt"));
		runCleanup("master", () -> DBManager.executeDBQueries(IdRepoConfigManager.getMASTERDbUrl(),
				IdRepoConfigManager.getMasterDbUser(), IdRepoConfigManager.getMasterDbPass(),
				IdRepoConfigManager.getMasterDbSchema(),
				getGlobalResourcePath() + "/" + "config/masterDataCertDataDeleteQueries.txt"));
		runCleanup("idrepo", () -> DBManager.executeDBQueries(IdRepoConfigManager.getIdRepoDbUrl(),
				IdRepoConfigManager.getIdRepoDbUser(), IdRepoConfigManager.getPMSDbPass(), "idrepo",
				getGlobalResourcePath() + "/" + "config/idrepoDeleteQueries.txt"));
	}

	private static void runCleanup(String schema, Runnable cleanup) {
		try {
			cleanup.run();
		} catch (Exception e) {
			logger.error("DB cleanup skipped for " + schema + ": " + e.getClass().getSimpleName() + " - "
					+ e.getMessage());
		}
	}
	
	public static String inputStringKeyWordHandeler(String jsonString, String testCaseName) {
		if (jsonString == null) {
			logger.info(" Request Json String is :" + jsonString);
			return jsonString;
		}

		for (Map.Entry<String, String> ridToken : RID_TOKENS.entrySet()) {
			if (jsonString.contains(ridToken.getKey()))
				jsonString = replaceKeywordWithValue(jsonString, ridToken.getKey(), ridToken.getValue());
		}
		if (jsonString.contains(RIDV2FRESH_TOKEN))
			jsonString = replaceKeywordWithValue(jsonString, RIDV2FRESH_TOKEN, freshRidV2());
		if (jsonString.contains(UNUSED_UIN_TOKEN))
			jsonString = replaceKeywordWithValue(jsonString, UNUSED_UIN_TOKEN, unusedUin());
		return jsonString;
	}

	/**
	 * Asserts a GetDraftV2 response has no UIN yet (LOST packet with generateUin=false).
	 * <p>
	 * Never throws: an unparsable body becomes a {@code FAIL} result.
	 *
	 * @param response GetDraftV2 response
	 * @return a "UIN" validation row: {@code PASS} when {@code response.identity.UIN} is absent,
	 *         null or blank, otherwise {@code FAIL} with the allocated UIN as actual value
	 */
	public OutputValidationDto assertDraftUinNotAllocated(Response response) {
		// An error response also has no UIN - it must fail, not pass as "not allocated"
		boolean draftReturned = isSuccessfulDraftResponse(response.asString());
		String actualUin = extractDraftUin(response.asString());
		boolean uinAbsentOrBlank = actualUin == null || actualUin.isBlank();
		OutputValidationDto result = new OutputValidationDto();
		result.setFieldName("response.identity.UIN");
		result.setFieldHierarchy("response.identity.UIN");
		result.setExpValue("absent/blank (no UIN allocated yet)");
		result.setActualValue(!draftReturned ? "no draft in response (error response)"
				: uinAbsentOrBlank ? "NOT ALLOCATED (as expected)" : actualUin);
		result.setStatus(draftReturned && uinAbsentOrBlank ? "PASS" : GlobalConstants.FAIL_STRING);
		return result;
	}

	// Asserts a getDraft(V2) response carries exactly the expected UIN - used by "UinEquals" test cases
	public OutputValidationDto assertDraftUinEquals(Response response, String expectedUin) {
		String actualUin = extractDraftUin(response.asString());
		boolean matches = actualUin != null && !expectedUin.isBlank() && actualUin.equals(expectedUin);
		OutputValidationDto result = new OutputValidationDto();
		result.setFieldName("response.identity.UIN");
		result.setFieldHierarchy("response.identity.UIN");
		result.setExpValue(expectedUin);
		result.setActualValue(actualUin);
		result.setStatus(matches ? "PASS" : GlobalConstants.FAIL_STRING);
		return result;
	}

	// Asserts a getDraft(V2) identity exists but lacks the field - used by "DraftFieldAbsent" test cases
	public OutputValidationDto assertDraftIdentityFieldAbsent(Response response, String field) {
		JSONObject identity = extractDraftIdentity(response.asString());
		boolean absent = !field.isBlank() && identity != null && (!identity.has(field) || identity.isNull(field));
		OutputValidationDto result = new OutputValidationDto();
		result.setFieldName("response.identity." + field);
		result.setFieldHierarchy("response.identity." + field);
		result.setExpValue("absent (draft identity present)");
		result.setActualValue(identity == null ? "no draft identity in response"
				: absent ? "ABSENT (as expected)" : String.valueOf(identity.get(field)));
		result.setStatus(absent ? "PASS" : GlobalConstants.FAIL_STRING);
		return result;
	}

	// Pulls response.identity.UIN out of a getDraft response; null if absent/blank at any level.
	private String extractDraftUin(String responseBody) {
		JSONObject identity = extractDraftIdentity(responseBody);
		if (identity == null || !identity.has("UIN") || identity.isNull("UIN")) {
			return null;
		}
		String uin = identity.optString("UIN", "").trim();
		return uin.isEmpty() ? null : uin;
	}

	// True when the body has a non-null "response" and no non-empty "errors" array.
	private boolean isSuccessfulDraftResponse(String responseBody) {
		try {
			JSONObject responseJson = new JSONObject(responseBody);
			JSONArray errors = responseJson.optJSONArray("errors");
			boolean hasErrors = errors != null && errors.length() > 0;
			return !hasErrors && responseJson.has(GlobalConstants.RESPONSE) && !responseJson.isNull(GlobalConstants.RESPONSE);
		} catch (Exception e) {
			logger.error("Could not parse getDraft response: " + e.getMessage());
			return false;
		}
	}

	// Pulls response.identity out of a getDraft response; null if absent or not an object.
	private JSONObject extractDraftIdentity(String responseBody) {
		try {
			JSONObject responseJson = new JSONObject(responseBody);
			if (!responseJson.has(GlobalConstants.RESPONSE) || responseJson.isNull(GlobalConstants.RESPONSE)) {
				return null;
			}
			JSONObject respBody = responseJson.getJSONObject(GlobalConstants.RESPONSE);
			if (!respBody.has(GlobalConstants.IDENTITY) || respBody.isNull(GlobalConstants.IDENTITY)) {
				return null;
			}
			Object identityObj = respBody.get(GlobalConstants.IDENTITY);
			return identityObj instanceof JSONObject ? (JSONObject) identityObj : null;
		} catch (Exception e) {
			logger.error("Could not parse getDraft response identity: " + e.getMessage());
			return null;
		}
	}

	/** Resolves $HANDLEVALUE:&lt;field&gt;$ tokens; delegates to {@link AdminTestUtil}. */
	public static String resolveGenericHandleValueTokens(String jsonString) {
		return AdminTestUtil.resolveSchemaHandleValueTokens(jsonString);
	}

	/** Generates a value satisfying the given schema field's validator; delegates to {@link AdminTestUtil}. */
	public static String generateSchemaFieldValue(String fieldName) {
		return AdminTestUtil.generateSchemaFieldValue(fieldName);
	}

	/** True when the live IdSchema declares at least one handle field. */
	public static boolean schemaHasAnyHandle() {
		JSONObject props = AdminTestUtil.getIdentitySchemaProperties();
		for (String fieldName : props.keySet()) {
			if (props.getJSONObject(fieldName).optBoolean("handle", false)) {
				return true;
			}
		}
		return false;
	}

	/** True when the schema declares at least one handle field of the given "type" ("string"/"array"). */
	public static boolean schemaHasHandleOfType(String type) {
		return resolveHandleOfType(type) != null;
	}

	/** First handle field of the given schema "type", or null if none — schema-driven, no field names. */
	public static String resolveHandleOfType(String type) {
		JSONObject props = AdminTestUtil.getIdentitySchemaProperties();
		List<String> fieldNames = new ArrayList<>(props.keySet());
		Collections.sort(fieldNames);
		for (String fieldName : fieldNames) {
			JSONObject fieldDef = props.getJSONObject(fieldName);
			if (fieldDef.optBoolean("handle", false) && type.equals(fieldDef.optString("type", "string"))) {
				return fieldName;
			}
		}
		return null;
	}

	/** True when the schema declares a handle field that is also in its "required" array. */
	public static boolean schemaHasRequiredHandle() {
		return resolveRequiredHandle() != null;
	}

	/** First handle field that is also required, or null if none. */
	public static String resolveRequiredHandle() {
		JSONObject props = AdminTestUtil.getIdentitySchemaProperties();
		List<String> fieldNames = new ArrayList<>(props.keySet());
		Collections.sort(fieldNames);
		for (String fieldName : fieldNames) {
			if (props.getJSONObject(fieldName).optBoolean("handle", false)
					&& isElementPresent(globalRequiredFields, fieldName)) {
				return fieldName;
			}
		}
		return null;
	}

	/** True when the schema's identity node permits fields it does not define ("additionalProperties":true). */
	public static boolean schemaAllowsAdditionalProperties() {
		AdminTestUtil.getIdentitySchemaProperties(); // ensure the flag is populated
		return Boolean.TRUE.equals(AdminTestUtil.globalIdentityAdditionalProperties);
	}

	/** First schema field that's claimable but not required — resolved from the live schema, excluding handles and complex $ref types. */
	public static String resolveOptionalClaimableField() {
		JSONObject props = AdminTestUtil.getIdentitySchemaProperties();
		List<String> fieldNames = new ArrayList<>(props.keySet());
		Collections.sort(fieldNames);
		for (String fieldName : fieldNames) {
			if (isElementPresent(globalRequiredFields, fieldName)) {
				continue;
			}
			JSONObject fieldDef = props.getJSONObject(fieldName);
			if (fieldDef.optBoolean("handle", false)) {
				continue;
			}
			String ref = fieldDef.optString("$ref", "");
			if (ref.contains("documentType") || ref.contains("biometricsType") || ref.contains("hashType")
					|| ref.contains("TaggedListType")) {
				continue;
			}
			if (fieldName.equals("selectedHandles") || fieldName.equals("IDSchemaVersion")) {
				continue;
			}
			return fieldName;
		}
		return null;
	}

	/** True when the schema has at least one field {@link #resolveOptionalClaimableField()} would return. */
	public static boolean schemaHasOptionalClaimableField() {
		return resolveOptionalClaimableField() != null;
	}

	/**
	 * Schema-driven AddIdentity templates put {@code documentType} metadata on {@code identity}
	 * (e.g. proofOfIdentity) but often only put {@code individualBiometrics} in {@code documents}.
	 * Id-repo writes {@code uin_document} / {@code uin_document_h} only for non-bio categories that
	 * appear in {@code request.documents} (same pattern as the local JMeter script).
	 * <p>
	 * For each identity field whose schema {@code $ref} is {@code documentType}, ensure a matching
	 * {@code documents[]} entry exists with a small URL-safe Base64 payload.
	 *
	 * @param inputJson rendered Add/Update Identity request body
	 * @return body with demographic document binaries added when missing
	 */
	public static String ensureDemographicDocumentsInRequest(String inputJson) {
		if (inputJson == null || inputJson.isBlank()) {
			return inputJson;
		}
		try {
			JSONObject root = new JSONObject(inputJson);
			if (!root.has("request")) {
				return inputJson;
			}
			JSONObject request = root.getJSONObject("request");
			if (!request.has("identity")) {
				return inputJson;
			}
			JSONObject identity = request.getJSONObject("identity");
			JSONArray documents = request.optJSONArray("documents");
			if (documents == null) {
				documents = new JSONArray();
				request.put("documents", documents);
			}

			java.util.Set<String> existingCategories = new java.util.HashSet<>();
			for (int i = 0; i < documents.length(); i++) {
				existingCategories.add(documents.getJSONObject(i).optString("category", ""));
			}

			JSONObject props = AdminTestUtil.getIdentitySchemaProperties();
			if (props == null) {
				return inputJson;
			}

			// Same placeholder bytes JMeter uses for proof docs (decoded: test_doc)
			final String demoDocValue = "dGVzdF9kb2M";
			int added = 0;
			List<String> fieldNames = new ArrayList<>(props.keySet());
			Collections.sort(fieldNames);
			for (String fieldName : fieldNames) {
				JSONObject fieldDef = props.optJSONObject(fieldName);
				if (fieldDef == null) {
					continue;
				}
				String ref = fieldDef.optString("$ref", "");
				if (!ref.contains("documentType")) {
					continue;
				}
				if (!identity.has(fieldName) || existingCategories.contains(fieldName)) {
					continue;
				}
				JSONObject doc = new JSONObject();
				doc.put("category", fieldName);
				doc.put("value", demoDocValue);
				documents.put(doc);
				existingCategories.add(fieldName);
				added++;
			}
			if (added > 0) {
				logger.info("Added " + added + " demographic document(s) to request.documents for uin_document coverage");
			}
			return root.toString();
		} catch (Exception e) {
			logger.warn("ensureDemographicDocumentsInRequest skipped: " + e.getMessage());
			return inputJson;
		}
	}

}