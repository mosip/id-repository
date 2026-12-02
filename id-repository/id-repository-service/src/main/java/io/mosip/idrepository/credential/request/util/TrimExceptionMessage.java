package io.mosip.idrepository.credential.request.util;

/**
 * Truncates exception messages before persisting to {@code credential_transaction.status_comment}.
 * <p>
 * Column is {@code character varying(512)}; oversized text would roll back the FAILED status
 * and retry-count update.
 * </p>
 */
public class TrimExceptionMessage {

	/** Maximum characters stored in {@code status_comment} (matches DDL varchar(512)). */
	public static final int MESSAGE_LENGTH = 400;

	/**
	 * Truncates the message to {@link #MESSAGE_LENGTH} characters.
	 *
	 * @param exceptionMessage raw error text from HTTP or stack trace; may be {@code null}
	 * @return truncated message safe for DB persistence, or {@code null} when input is null
	 */
	public String trimExceptionMessage(String exceptionMessage) {
		if (exceptionMessage == null) {
			return null;
		}
		return exceptionMessage.substring(0, Math.min(exceptionMessage.length(), MESSAGE_LENGTH));
	}
}
