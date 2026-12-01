package io.mosip.idrepository.core.test.exception;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.AccessDeniedException;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import com.fasterxml.jackson.databind.exc.InvalidFormatException;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.mosip.idrepository.core.constant.IdRepoErrorConstants;
import io.mosip.idrepository.core.dto.IdResponseDTO;
import io.mosip.idrepository.core.exception.AuthenticationException;
import io.mosip.idrepository.core.exception.IdRepoAppException;
import io.mosip.idrepository.core.exception.IdRepoAppUncheckedException;
import io.mosip.idrepository.core.exception.IdRepoExceptionHandler;
import io.mosip.idrepository.core.test.support.TestEnvSupport;
import io.mosip.kernel.core.exception.ServiceError;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.validation.Errors;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;

/**
 * The Class IdRepoExceptionHandlerTest.
 *
 * @author Manoj SP
 */
@RunWith(MockitoJUnitRunner.class)
public class IdRepoExceptionHandlerTest {

	private Map<String, String> id;

	/** The errors. */
	@Mock
	private Errors errors;

	@Mock
	ServletWebRequest request;

	/** The handler. */
	@InjectMocks
	private IdRepoExceptionHandler handler;

	public Map<String, String> getId() {
		return id;
	}

	public void setId(Map<String, String> id) {
		this.id = id;
	}

	/**
	 * Before.
	 */
	@Before
	public void before() {
		TestEnvSupport.initEnvUtil(TestEnvSupport.loadTestEnvironment());
		id = new HashMap<>();
		id.put("read", "mosip.id.read");
		id.put("create", "mosip.id.create");
		id.put("update", "mosip.id.update");
		id.put("deactivate", "mosip.vid.deactivate");
		id.put("regenerate", "mosip.vid.regenerate");
		ReflectionTestUtils.setField(handler, "id", id);
	}

	/**
	 * Test handle all exception.
	 */
	@Test
	public void testHandleAllException() {
		when(request.getHttpMethod()).thenReturn(HttpMethod.GET);
		ResponseEntity<Object> handleAllExceptions = ReflectionTestUtils.invokeMethod(handler, "handleAllExceptions",
				new RuntimeException("Runtime Exception"), request);
		IdResponseDTO response = (IdResponseDTO) handleAllExceptions.getBody();
		List<ServiceError> errorCode = response.getErrors();
		errorCode.forEach(e -> {
			assertEquals(IdRepoErrorConstants.UNKNOWN_ERROR.getErrorCode(), e.getErrorCode());
			assertEquals(IdRepoErrorConstants.UNKNOWN_ERROR.getErrorMessage(), e.getMessage());
		});
	}

	@Test
	public void testHandleInvalidIdException() {
		when(request.getHttpMethod()).thenReturn(HttpMethod.GET);
		ResponseEntity<Object> responseEntity = ReflectionTestUtils.invokeMethod(handler, "handleInvalidIdException",
				new io.mosip.kernel.core.idvalidator.exception.InvalidIDException("KER-IDV-004", "Invalid VID"),
				request);
		IdResponseDTO response = (IdResponseDTO) responseEntity.getBody();
		List<ServiceError> errorCode = response.getErrors();
		errorCode.forEach(e -> {
			assertEquals(IdRepoErrorConstants.INVALID_INPUT_PARAMETER.getErrorCode(), e.getErrorCode());
			assertEquals(String.format(IdRepoErrorConstants.INVALID_INPUT_PARAMETER.getErrorMessage(), "id"),
					e.getMessage());
		});
	}

	@Test
	public void testHandleNumberFormatException() {
		when(request.getHttpMethod()).thenReturn(HttpMethod.GET);
		ResponseEntity<Object> responseEntity = ReflectionTestUtils.invokeMethod(handler, "handleNumberFormatException",
				new NumberFormatException("For input string: \"3ds\""), request);
		IdResponseDTO response = (IdResponseDTO) responseEntity.getBody();
		List<ServiceError> errorCode = response.getErrors();
		errorCode.forEach(e -> {
			assertEquals(IdRepoErrorConstants.INVALID_INPUT_PARAMETER.getErrorCode(), e.getErrorCode());
			assertEquals(String.format(IdRepoErrorConstants.INVALID_INPUT_PARAMETER.getErrorMessage(), "id"),
					e.getMessage());
		});
	}

	@Test
	public void testHandleAllExceptionsNumberFormatRootCause() {
		when(request.getHttpMethod()).thenReturn(HttpMethod.GET);
		RuntimeException wrapped = new RuntimeException("salt key", new NumberFormatException("For input string: \"3ds\""));
		ResponseEntity<Object> responseEntity = ReflectionTestUtils.invokeMethod(handler, "handleAllExceptions",
				wrapped, request);
		IdResponseDTO response = (IdResponseDTO) responseEntity.getBody();
		List<ServiceError> errorCode = response.getErrors();
		errorCode.forEach(e -> {
			assertEquals(IdRepoErrorConstants.INVALID_INPUT_PARAMETER.getErrorCode(), e.getErrorCode());
		});
	}

	/**
	 * Test handle exception internal.
	 */
	@Test
	public void testHandleExceptionInternal() {
		when(request.getHttpMethod()).thenReturn(HttpMethod.POST);
		ResponseEntity<Object> handleExceptionInternal = ReflectionTestUtils.invokeMethod(handler,
				"handleExceptionInternal",
				new HttpMediaTypeNotSupportedException("Http Media Type Not Supported Exception"), null, null,
				HttpStatus.EXPECTATION_FAILED, request);
		IdResponseDTO response = (IdResponseDTO) handleExceptionInternal.getBody();
		List<ServiceError> errorCode = response.getErrors();
		errorCode.forEach(e -> {
			assertEquals(IdRepoErrorConstants.INVALID_REQUEST.getErrorCode(), e.getErrorCode());
			assertEquals(IdRepoErrorConstants.INVALID_REQUEST.getErrorMessage(), e.getMessage());
		});
	}
	

	/**
	 * Test handle exception internal.
	 */
	@Test
	public void testHandleExceptionInternal_HttpMessageNotReadableException() {
		WebRequest request = new ServletWebRequest(new MockHttpServletRequest("POST", "deactivate"));
		HttpInputMessage httpInputMessage = mock(HttpInputMessage.class);
		HttpMessageNotReadableException httpMessageNotReadableException = new HttpMessageNotReadableException(
				"invalid body", new DateTimeParseException("invalid", "", 0), httpInputMessage);
		Class<? extends Throwable> class1 = httpMessageNotReadableException.getCause().getClass();
		class1.isAssignableFrom(InvalidFormatException.class);
		ResponseEntity<Object> handleExceptionInternal = ReflectionTestUtils.invokeMethod(handler,
				"handleExceptionInternal",
				httpMessageNotReadableException, null, null,
				HttpStatus.EXPECTATION_FAILED, request);
		IdResponseDTO response = (IdResponseDTO) handleExceptionInternal.getBody();
		List<ServiceError> errorCode = response.getErrors();
		errorCode.forEach(e -> {
			assertEquals(IdRepoErrorConstants.INVALID_INPUT_PARAMETER.getErrorCode(), e.getErrorCode());
			assertEquals(String.format(IdRepoErrorConstants.INVALID_INPUT_PARAMETER.getErrorMessage(), "requesttime"), e.getMessage());
		});
	}

	/**
	 * Test handle id app exception.
	 */
	@Test
	public void testHandleIdAppException() {
		when(request.getHttpMethod()).thenReturn(HttpMethod.PATCH);
		ResponseEntity<Object> handleIdAppException = ReflectionTestUtils.invokeMethod(handler, "handleIdAppException",
				new IdRepoAppException(IdRepoErrorConstants.INVALID_REQUEST), request);
		IdResponseDTO response = (IdResponseDTO) handleIdAppException.getBody();
		List<ServiceError> errorCode = response.getErrors();
		errorCode.forEach(e -> {
			assertEquals(IdRepoErrorConstants.INVALID_REQUEST.getErrorCode(), e.getErrorCode());
			assertEquals(IdRepoErrorConstants.INVALID_REQUEST.getErrorMessage(), e.getMessage());
		});
	}

	@Test
	public void testHandleIdAppExceptionRecordsMicrometerCounter() {
		SimpleMeterRegistry registry = new SimpleMeterRegistry();
		ReflectionTestUtils.setField(handler, "meterRegistry", registry);
		when(request.getHttpMethod()).thenReturn(HttpMethod.POST);
		ResponseEntity<Object> entity = ReflectionTestUtils.invokeMethod(handler, "handleIdAppException",
				new IdRepoAppException(IdRepoErrorConstants.FILE_STORAGE_ACCESS_ERROR), request);
		assertEquals(HttpStatus.OK, entity.getStatusCode());
		assertEquals(1.0, registry.counter("idrepo.api.errors", "code",
				IdRepoErrorConstants.FILE_STORAGE_ACCESS_ERROR.getErrorCode()).count(), 0.0);
	}

	/**
	 * Test handle id app exception with cause.
	 */
	@Test
	public void testHandleIdAppExceptionWithCause() {
		when(request.getHttpMethod()).thenReturn(HttpMethod.GET);
		IdRepoAppException ex = new IdRepoAppException(IdRepoErrorConstants.INVALID_REQUEST,
				new IdRepoAppException(IdRepoErrorConstants.INVALID_REQUEST));
		ResponseEntity<Object> handleIdAppException = ReflectionTestUtils.invokeMethod(handler, "handleIdAppException",
				ex, request);
		IdResponseDTO response = (IdResponseDTO) handleIdAppException.getBody();
		List<ServiceError> errorCode = response.getErrors();
		errorCode.forEach(e -> {
			assertEquals(IdRepoErrorConstants.INVALID_REQUEST.getErrorCode(), e.getErrorCode());
			assertEquals(IdRepoErrorConstants.INVALID_REQUEST.getErrorMessage(), e.getMessage());
		});
	}

	@Test
	public void testHandleIdAppExceptionWithUncheckedCause() {
		when(request.getHttpMethod()).thenReturn(HttpMethod.POST);
		IdRepoAppUncheckedException ex = new IdRepoAppUncheckedException(IdRepoErrorConstants.INVALID_REQUEST,
				new IdRepoAppUncheckedException(IdRepoErrorConstants.INVALID_REQUEST));
		ResponseEntity<Object> handleIdAppException = ReflectionTestUtils.invokeMethod(handler,
				"handleIdAppUncheckedException", ex, request);
		IdResponseDTO response = (IdResponseDTO) handleIdAppException.getBody();
		List<ServiceError> errorCode = response.getErrors();
		errorCode.forEach(e -> {
			assertEquals(IdRepoErrorConstants.INVALID_REQUEST.getErrorCode(), e.getErrorCode());
			assertEquals(IdRepoErrorConstants.INVALID_REQUEST.getErrorMessage(), e.getMessage());
		});
	}

	@Test
	public void testHandleIdAppUncheckedException() {
		when(request.getHttpMethod()).thenReturn(HttpMethod.PATCH);
		IdRepoAppUncheckedException ex = new IdRepoAppUncheckedException(IdRepoErrorConstants.INVALID_REQUEST,
				new IdRepoAppException(IdRepoErrorConstants.INVALID_REQUEST));
		ResponseEntity<Object> handleIdAppUncheckedException = ReflectionTestUtils.invokeMethod(handler,
				"handleIdAppUncheckedException", ex, request);
		IdResponseDTO response = (IdResponseDTO) handleIdAppUncheckedException.getBody();
		List<ServiceError> errorCode = response.getErrors();
		errorCode.forEach(e -> {
			assertEquals(IdRepoErrorConstants.INVALID_REQUEST.getErrorCode(), e.getErrorCode());
			assertEquals(IdRepoErrorConstants.INVALID_REQUEST.getErrorMessage(), e.getMessage());
		});
	}

	@Test
	public void testHandleAccessDeniedException() {
		when(request.getHttpMethod()).thenReturn(HttpMethod.PATCH);
		AccessDeniedException ex = new AccessDeniedException("");
		ResponseEntity<Object> handleAccessDeniedException = ReflectionTestUtils.invokeMethod(handler,
				"handleAccessDeniedException", ex, request);
		IdResponseDTO response = (IdResponseDTO) handleAccessDeniedException.getBody();
		List<ServiceError> errorCode = response.getErrors();
		errorCode.forEach(e -> {
			assertEquals(IdRepoErrorConstants.AUTHORIZATION_FAILED.getErrorCode(), e.getErrorCode());
			assertEquals(IdRepoErrorConstants.AUTHORIZATION_FAILED.getErrorMessage(), e.getMessage());
		});
	}

	/**
	 * Test handle exception internal with object.
	 */
	@Test
	public void testHandleExceptionInternalWithObject() {
		when(request.getHttpMethod()).thenReturn(HttpMethod.GET);
		ResponseEntity<Object> handleExceptionInternal = ReflectionTestUtils.invokeMethod(handler,
				"handleExceptionInternal",
				new HttpMediaTypeNotSupportedException("Http Media Type Not Supported Exception"), null, null, null,
				request);
		IdResponseDTO response = (IdResponseDTO) handleExceptionInternal.getBody();
		response.getErrors();
	}

	@Test
	public void testHandleExceptionInternalWithOtherException() {
		when(request.getHttpMethod()).thenReturn(HttpMethod.POST);
		ResponseEntity<Object> handleExceptionInternal = ReflectionTestUtils.invokeMethod(handler,
				"handleExceptionInternal", new IdRepoAppException(), null, null, null, request);
		IdResponseDTO response = (IdResponseDTO) handleExceptionInternal.getBody();
		response.getErrors();
	}

	@Test
	public void testHandleAuthenticationException() {
		when(request.getHttpMethod()).thenReturn(HttpMethod.POST);
		ResponseEntity<Object> handleAuthenticationException = ReflectionTestUtils.invokeMethod(handler,
				"handleAuthenticationException",
				new AuthenticationException(IdRepoErrorConstants.AUTHORIZATION_FAILED, 401), request);
		IdResponseDTO response = (IdResponseDTO) handleAuthenticationException.getBody();
		response.getErrors().forEach(e -> {
			assertEquals(IdRepoErrorConstants.AUTHORIZATION_FAILED.getErrorCode(), e.getErrorCode());
			assertEquals(IdRepoErrorConstants.AUTHORIZATION_FAILED.getErrorMessage(), e.getMessage());
		});
	}
	
	@Test
	public void testHandleIdAppExceptionWithOperation() {
		when(request.getHttpMethod()).thenReturn(HttpMethod.POST);
		IdRepoAppException ex = new IdRepoAppException(IdRepoErrorConstants.INVALID_REQUEST,
				new IdRepoAppException(IdRepoErrorConstants.INVALID_REQUEST),"regenerate");
		ResponseEntity<Object> handleIdAppException = ReflectionTestUtils.invokeMethod(handler, "handleIdAppException",
				ex, request);
		IdResponseDTO response = (IdResponseDTO) handleIdAppException.getBody();
		List<ServiceError> errorCode = response.getErrors();
		errorCode.forEach(e -> {
			assertEquals(IdRepoErrorConstants.INVALID_REQUEST.getErrorCode(), e.getErrorCode());
			assertEquals(IdRepoErrorConstants.INVALID_REQUEST.getErrorMessage(), e.getMessage());
		});
	}
}