package io.mosip.idrepository.credential.store.provider;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import io.mosip.idrepository.core.dto.CredentialServiceRequestDto;
import io.mosip.idrepository.core.dto.DocumentsDTO;
import io.mosip.idrepository.core.dto.IdResponseDTO;
import io.mosip.idrepository.core.dto.ResponseDTO;
import io.mosip.idrepository.credential.store.constant.CredentialConstants;
import io.mosip.idrepository.credential.store.dto.AllowedKycDto;
import io.mosip.idrepository.credential.store.dto.PartnerCredentialTypePolicyDto;
import io.mosip.idrepository.credential.store.dto.PolicyAttributesDto;
import io.mosip.idrepository.credential.store.dto.Source;

/**
 * Security regression tests for {@link CredentialProvider#prepareSharableAttributes}.
 * <p>
 * Verifies fail-closed behaviour: photo (and other request attributes) are shared only when
 * present on the partner policy allowlist; an empty policy with caller-requested attributes
 * must yield an empty share set.
 * </p>
 */
public class CredentialProviderPolicyIntersectionTest {

	private CredentialProvider provider;
	private MockEnvironment env;

	@Before
	public void setUp() {
		provider = new CredentialProvider();
		env = new MockEnvironment();
		env.setProperty(CredentialConstants.CREDENTIAL_PHOTO_ATTRIBUTE_NAMES, "photo");
		env.setProperty(CredentialConstants.CREDENTIAL_NAME_ATTRIBUTE_NAMES, "name,fullName");
		ReflectionTestUtils.setField(provider, "env", env);
	}

	@Test
	public void photoRequestedWithoutPolicyPhotoIsExcluded() throws Exception {
		PartnerCredentialTypePolicyDto policy = policyWithAttributes(demographic("email"));
		CredentialServiceRequestDto request = requestWith("photo", "email");
		IdResponseDTO identity = identityWithEmail("a@b.c");

		Map<AllowedKycDto, Object> shared = provider.prepareSharableAttributes(identity, policy, request);

		assertTrue(shared.keySet().stream().anyMatch(a -> "email".equals(a.getAttributeName())));
		assertFalse(shared.keySet().stream().anyMatch(a -> "photo".equalsIgnoreCase(a.getAttributeName())));
	}

	@Test
	public void emptyPolicyWithUserRequestedAttributesSharesNothing() throws Exception {
		PartnerCredentialTypePolicyDto policy = policyWithAttributes();
		CredentialServiceRequestDto request = requestWith("email", "photo");
		IdResponseDTO identity = identityWithEmail("a@b.c");

		Map<AllowedKycDto, Object> shared = provider.prepareSharableAttributes(identity, policy, request);

		assertTrue(shared.isEmpty());
	}

	private static PartnerCredentialTypePolicyDto policyWithAttributes(AllowedKycDto... attributes) {
		PolicyAttributesDto policyAttributes = new PolicyAttributesDto();
		policyAttributes.setShareableAttributes(List.of(attributes));
		PartnerCredentialTypePolicyDto policy = new PartnerCredentialTypePolicyDto();
		policy.setPolicies(policyAttributes);
		return policy;
	}

	private static AllowedKycDto demographic(String name) {
		Source source = new Source();
		source.setAttribute(name);
		AllowedKycDto dto = new AllowedKycDto();
		dto.setAttributeName(name);
		dto.setSource(List.of(source));
		return dto;
	}

	private static CredentialServiceRequestDto requestWith(String... attrs) {
		CredentialServiceRequestDto request = new CredentialServiceRequestDto();
		request.setRequestId("req-1");
		request.setSharableAttributes(List.of(attrs));
		request.setAdditionalData(new HashMap<>());
		return request;
	}

	private static IdResponseDTO identityWithEmail(String email) {
		ResponseDTO response = new ResponseDTO();
		response.setIdentity(Map.of("email", email));
		response.setDocuments(List.<DocumentsDTO>of());
		IdResponseDTO identity = new IdResponseDTO();
		identity.setResponse(response);
		return identity;
	}
}
