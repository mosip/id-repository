package io.mosip.idrepository.credential.request.util;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.junit.MockitoJUnitRunner;

@RunWith(MockitoJUnitRunner.class)
public class TrimExceptionMessageTest {

	private final TrimExceptionMessage trimExceptionMessage = new TrimExceptionMessage();

	@Test
	public void trimShortMessageUnchanged() {
		String message = "short error";
		assertEquals(message, trimExceptionMessage.trimExceptionMessage(message));
	}

	@Test
	public void trimLongMessageToMaxLength() {
		String message = "x".repeat(600);
		String trimmed = trimExceptionMessage.trimExceptionMessage(message);
		assertEquals(TrimExceptionMessage.MESSAGE_LENGTH, trimmed.length());
		assertEquals("x".repeat(TrimExceptionMessage.MESSAGE_LENGTH), trimmed);
	}

	@Test
	public void trimMessageExactlyAtMaxLength() {
		String message = "y".repeat(TrimExceptionMessage.MESSAGE_LENGTH);
		assertEquals(message, trimExceptionMessage.trimExceptionMessage(message));
	}

	@Test
	public void trimNullReturnsNull() {
		assertEquals(null, trimExceptionMessage.trimExceptionMessage(null));
	}
}
