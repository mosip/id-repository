package io.mosip.idrepository.identity.controller;

import static io.mosip.idrepository.core.constant.IdRepoConstants.VID_EVENT_SECRET;
import static io.mosip.idrepository.core.constant.IdRepoConstants.VID_EVENT_TOPIC;

import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.mosip.idrepository.core.dto.CredentialIssueRequestWrapperDto;
import io.mosip.idrepository.core.logger.IdRepoLogger;
import io.mosip.idrepository.core.security.IdRepoSecurityManager;
import io.mosip.idrepository.core.util.EnvUtil;
import io.mosip.idrepository.manager.CredentialStatusManager;
import io.mosip.kernel.core.logger.spi.Logger;
import io.mosip.kernel.core.util.DateUtils2;
import io.mosip.kernel.core.websub.model.EventModel;
import io.mosip.kernel.websub.api.annotation.PreAuthenticateContentAndVerifyIntent;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * WebSub callback endpoint for VID lifecycle events affecting identity linkage.
 */
@RestController
@Tag(name = "vid-event-callback-controller", description = "Vid Event Callback Controller")
public class VidEventCallbackController {

	private static final Logger mosipLogger = IdRepoLogger.getLogger(VidEventCallbackController.class);

	@Autowired
	/** Status manager. */
	private CredentialStatusManager statusManager;

	@Autowired
	/** Mapper. */
	private ObjectMapper mapper;

	@SuppressWarnings("unchecked")
	@PostMapping(path = "/callback/vid_credential_status_update", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
	@Operation(summary = "handleVidEvent", description = "handleVidEvent", tags = { "vid-event-callback-controller" })
	@ApiResponses(value = {
			@ApiResponse(responseCode = "200", description = "Request authenticated successfully"),
			@ApiResponse(responseCode = "201", description = "Created" ,content = @Content(schema = @Schema(hidden = true))),
			@ApiResponse(responseCode = "401", description = "Unauthorized" ,content = @Content(schema = @Schema(hidden = true))),
			@ApiResponse(responseCode = "403", description = "Forbidden" ,content = @Content(schema = @Schema(hidden = true))),
			@ApiResponse(responseCode = "404", description = "Not Found" ,content = @Content(schema = @Schema(hidden = true)))})
	@PreAuthenticateContentAndVerifyIntent(secret = "${" + VID_EVENT_SECRET
			+ "}", callback = "/idrepository/v1/identity/callback/vid_credential_status_update", topic = "${" + VID_EVENT_TOPIC + "}")
	/**
	 * Handle vid event.
	 * @param eventModel event model
	 */
	public void handleVidEvent(@RequestBody EventModel eventModel) {
		try {
			Map<String, Object> data = eventModel.getEvent().getData();
			normalizeTimestampFields(data);
			normalizeTimestampFields(data.get("request"));
			normalizeTimestampFields(data.get("idaEvent"));
			if (((String) data.get("status")).contentEquals(EnvUtil.getVidActiveStatus())) {
				statusManager.credentialRequestResponseConsumer(
						mapper.convertValue(data.get("request"), CredentialIssueRequestWrapperDto.class),
						mapper.convertValue(data.get("response"), Map.class));
			} else {
				statusManager.idaEventConsumer(mapper.convertValue(data.get("idaEvent"), EventModel.class));
			}
		} catch (ResponseStatusException e) {
			throw e;
		} catch (Exception e) {
			mosipLogger.error(IdRepoSecurityManager.getUser(), getClass().getSimpleName(), "handleVidEvent",
					e.getMessage());
			// Non-2xx so the WebSub hub retries instead of silently dropping the update.
			throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "VID credential status callback failed",
					e);
		}
	}

	/**
	 * Rewrites known timestamp fields to UTC millis via {@link DateUtils2#toUTCMillisString(String)}
	 * so Jackson can bind {@code LocalDateTime} with the configured {@code SSS} pattern.
	 */
	@SuppressWarnings("unchecked")
	private static void normalizeTimestampFields(Object node) {
		if (!(node instanceof Map<?, ?> raw)) {
			return;
		}
		Map<String, Object> map = (Map<String, Object>) raw;
		normalizeField(map, "requesttime");
		normalizeField(map, "timestamp");
		normalizeField(map, "publishedOn");
		normalizeField(map, "expiry_timestamp");
		Object nested = map.get("request");
		if (nested instanceof Map) {
			normalizeTimestampFields(nested);
		}
	}

	private static void normalizeField(Map<String, Object> map, String field) {
		Object value = map.get(field);
		if (value instanceof String s && !s.isBlank()) {
			map.put(field, DateUtils2.toUTCMillisString(s));
		}
	}
}
