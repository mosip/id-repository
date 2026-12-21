package io.mosip.idrepository.credential.request.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class CredReqRestUtilTokenExtractTest {

	@Test
	public void extractTokenFromNestedResponse() {
		String body = "{\"response\":{\"token\":\"abc.def.ghi\"}}";
		assertEquals("abc.def.ghi", CredReqRestUtil.extractTokenFromAuthResponseBody(body));
	}

	@Test
	public void extractTokenFromAccessToken() {
		String body = "{\"access_token\":\"plain-token\"}";
		assertEquals("plain-token", CredReqRestUtil.extractTokenFromAuthResponseBody(body));
	}

	@Test
	public void extractTokenFromNestedAccessTokenAndJwt() {
		assertEquals("nested-at",
				CredReqRestUtil.extractTokenFromAuthResponseBody("{\"response\":{\"accessToken\":\"nested-at\"}}"));
		assertEquals("jwt-token",
				CredReqRestUtil.extractTokenFromAuthResponseBody("{\"jwt\":\"jwt-token\"}"));
	}

	@Test
	public void extractTokenReturnsNullWhenAbsent() {
		assertNull(CredReqRestUtil.extractTokenFromAuthResponseBody("{\"response\":{}}"));
		assertNull(CredReqRestUtil.extractTokenFromAuthResponseBody(""));
		assertNull(CredReqRestUtil.extractTokenFromAuthResponseBody(null));
	}
}
