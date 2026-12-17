package io.mosip.idrepository.core.util;

import java.util.UUID;

/**
 * Shared helpers for ID Repository (aligned with Pre-Reg {@code GenericUtil} where applicable).
 */
public final class GenericUtil {

	private GenericUtil() {
	}

	/**
	 * Masks an identifier for service logs.
	 * <p>
	 * Email → {@code a***@domain}; phone (10–12 digits, optional {@code +}) → last 4 visible;
	 * UUID → {@code ***} + last 6; other values → {@code ***} + length-scaled suffix.
	 * </p>
	 *
	 * @param value identifier / email / phone; may be {@code null}
	 * @return masked form, or a single space when {@code value} is null/blank
	 */
	public static String maskIdentifier(String value) {
		if (value == null || value.isBlank()) {
			return " ";
		}
		String trimmed = value.trim();
		int atIndex = trimmed.indexOf('@');
		if (atIndex > 0 && atIndex < trimmed.length() - 1) {
			String local = trimmed.substring(0, atIndex);
			String domain = trimmed.substring(atIndex);
			return local.charAt(0) + "***" + domain;
		}
		if (trimmed.matches("\\+?\\d{10,12}")) {
			boolean hasPlus = trimmed.startsWith("+");
			String digits = hasPlus ? trimmed.substring(1) : trimmed;
			if (digits.length() <= 4) {
				return (hasPlus ? "+" : "") + "****";
			}
			String masked = "*".repeat(digits.length() - 4) + digits.substring(digits.length() - 4);
			return (hasPlus ? "+" : "") + masked;
		}
		if (isUuid(trimmed)) {
			return "***" + trimmed.substring(trimmed.length() - 6);
		}
		// Scale visible suffix: fixed 4 chars would expose most of a short id (e.g. "admin").
		int visible = Math.min(4, trimmed.length() / 3);
		if (visible <= 0) {
			return "***";
		}
		return "***" + trimmed.substring(trimmed.length() - visible);
	}

	/**
	 * @param value candidate UUID string
	 * @return {@code true} when {@code value} parses as a UUID
	 */
	public static boolean isUuid(String value) {
		if (value == null || value.isBlank()) {
			return false;
		}
		try {
			UUID.fromString(value.trim());
			return true;
		} catch (IllegalArgumentException ex) {
			return false;
		}
	}
}
