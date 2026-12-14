package io.mosip.idrepository.core.util.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import io.mosip.idrepository.core.util.GenericUtil;

/**
 * Tests for {@link GenericUtil#maskIdentifier(String)} (Pre-Reg-aligned).
 */
public class GenericUtilTest {

	@Test
	public void maskIdentifierHandlesBlankEmailPhoneUuidAndGeneric() {
		assertEquals(" ", GenericUtil.maskIdentifier(null));
		assertEquals(" ", GenericUtil.maskIdentifier("  "));
		assertEquals("u***@example.com", GenericUtil.maskIdentifier("user@example.com"));
		assertEquals("******3210", GenericUtil.maskIdentifier("9876543210"));
		assertEquals("******7890", GenericUtil.maskIdentifier("1234567890"));
		assertEquals("***174000", GenericUtil.maskIdentifier("123e4567-e89b-12d3-a456-426614174000"));
		assertEquals("***mnop", GenericUtil.maskIdentifier("abcdefghijklmnop"));
	}

	@Test
	public void isUuidDetectsCanonicalUuid() {
		assertTrue(GenericUtil.isUuid("123e4567-e89b-12d3-a456-426614174000"));
		assertFalse(GenericUtil.isUuid("not-a-uuid"));
		assertFalse(GenericUtil.isUuid(null));
	}
}
