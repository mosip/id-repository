package io.mosip.idrepository.core.test.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import org.junit.After;
import org.junit.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import io.mosip.idrepository.core.security.IdRepoSecurityManager;
import io.mosip.kernel.core.authmanager.authadapter.model.AuthUserDetails;
import io.mosip.kernel.core.authmanager.authadapter.model.MosipUserDto;

/**
 * Resolves empty {@link IdRepoSecurityManager#getUser()}: null preferred_username on
 * AuthUserDetails, and missing SecurityContext (jobs / after-commit) via self-token.
 */
public class IdRepoSecurityManagerGetUserTest {

	@After
	public void clearContext() {
		SecurityContextHolder.clearContext();
		IdRepoSecurityManager.clearAccessTokenSupplier();
	}

	@Test
	public void getUserReturnsEmptyWhenNoAuthenticationAndNoSelfToken() {
		SecurityContextHolder.clearContext();
		assertEquals("", IdRepoSecurityManager.getUser());
	}

	@Test
	public void getUserUsesSelfTokenWhenSecurityContextMissing() {
		// Inbound/self JWT has preferred_username, but audit runs on a thread with no
		// SecurityContext (job / after-commit without delegation).
		SecurityContextHolder.clearContext();
		String token = unsignedJwt(
				"{\"preferred_username\":\"service-account-mosip-idrepo-client\",\"azp\":\"mosip-idrepo-client\"}");
		IdRepoSecurityManager.registerAccessTokenSupplier(() -> token);
		assertEquals("service-account-mosip-idrepo-client", IdRepoSecurityManager.getUser());
	}

	@Test
	public void getUserUsesAuthUserDetailsUsername() {
		MosipUserDto dto = new MosipUserDto();
		dto.setUserId("service-account-mosip-regproc-client");
		AuthUserDetails principal = new AuthUserDetails(dto, "token");
		SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal, null,
				List.of(new SimpleGrantedAuthority("ROLE_ID_REPOSITORY"))));
		assertEquals("service-account-mosip-regproc-client", IdRepoSecurityManager.getUser());
	}

	@Test
	public void getUserFallsBackToAzpWhenPreferredUsernameMissingFromAuthUserDetails() {
		// Auth adapter stored null userId; token still has azp (client-credentials shape).
		MosipUserDto dto = new MosipUserDto();
		dto.setUserId(null);
		String token = unsignedJwt("{\"azp\":\"mosip-regproc-client\",\"sub\":\"f:uuid:client\"}");
		AuthUserDetails principal = new AuthUserDetails(dto, token);
		SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal, null,
				List.of(new SimpleGrantedAuthority("ROLE_ID_REPOSITORY"))));
		assertEquals("mosip-regproc-client", IdRepoSecurityManager.getUser());
	}

	@Test
	public void getUserFallsBackToSubWhenAzpAlsoMissing() {
		MosipUserDto dto = new MosipUserDto();
		dto.setUserId(null);
		String token = unsignedJwt("{\"sub\":\"service-account-fallback\"}");
		AuthUserDetails principal = new AuthUserDetails(dto, token);
		SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal, null,
				List.of(new SimpleGrantedAuthority("ROLE_ID_REPOSITORY"))));
		assertEquals("service-account-fallback", IdRepoSecurityManager.getUser());
	}

	@Test
	public void getUserFallsBackToKeycloakClientIdClaim() {
		MosipUserDto dto = new MosipUserDto();
		dto.setUserId(null);
		String token = unsignedJwt("{\"clientId\":\"mosip-idrepo-client\"}");
		AuthUserDetails principal = new AuthUserDetails(dto, token);
		SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal, null,
				List.of(new SimpleGrantedAuthority("ROLE_ID_REPOSITORY"))));
		assertEquals("mosip-idrepo-client", IdRepoSecurityManager.getUser());
	}

	@Test
	public void userIdFromAccessTokenPrefersPreferredUsername() {
		String token = unsignedJwt(
				"{\"preferred_username\":\"service-account-mosip-regproc-client\",\"azp\":\"other\",\"sub\":\"x\"}");
		assertEquals("service-account-mosip-regproc-client", IdRepoSecurityManager.userIdFromAccessToken(token));
	}

	@Test
	public void userIdFromAccessTokenReturnsNullForGarbage() {
		assertEquals(null, IdRepoSecurityManager.userIdFromAccessToken("not-a-jwt"));
		assertTrue(IdRepoSecurityManager.userIdFromAccessToken(null) == null);
	}

	private static String unsignedJwt(String payloadJson) {
		String header = Base64.getUrlEncoder().withoutPadding()
				.encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8));
		String payload = Base64.getUrlEncoder().withoutPadding()
				.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
		return header + "." + payload + ".";
	}
}
