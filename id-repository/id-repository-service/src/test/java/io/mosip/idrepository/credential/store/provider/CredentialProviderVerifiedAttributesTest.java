package io.mosip.idrepository.credential.store.provider;

import static org.junit.Assert.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.mosip.idrepository.core.dto.CredentialServiceRequestDto;
import io.mosip.idrepository.core.dto.IdResponseDTO;
import io.mosip.idrepository.core.dto.ResponseDTO;
import io.mosip.idrepository.credential.store.dto.AllowedKycDto;
import io.mosip.idrepository.credential.store.dto.PartnerCredentialTypePolicyDto;
import io.mosip.idrepository.credential.store.dto.PolicyAttributesDto;
import io.mosip.idrepository.credential.store.dto.Source;
import io.mosip.idrepository.identity.entity.Uin;
import io.mosip.idrepository.identity.service.impl.IdRepoProxyServiceImpl;

public class CredentialProviderVerifiedAttributesTest {

    @Test
    public void verifiedAttributesRespectSelectionAndPreserveMetadata() throws Exception {
        CredentialProvider provider = new CredentialProvider();
        org.springframework.test.util.ReflectionTestUtils.setField(
                provider, "env", new org.springframework.mock.env.MockEnvironment());
        ObjectMapper mapper = new ObjectMapper();
        IdRepoProxyServiceImpl proxy = new IdRepoProxyServiceImpl();
        ReflectionTestUtils.setField(proxy, "mapper", mapper);
        ReflectionTestUtils.setField(proxy, "id", Map.of("read", "identity.read"));

        List<Map<String, Object>> metadata = List.of(
                Map.of("trustFramework", "uk_tfida", "verificationProcess", "None",
                        "claims", List.of("email"), "metadata", Map.of("assuranceLevel", "high")),
                Map.of("trustFramework", "eidas", "verificationProcess", "None",
                        "claims", List.of("email")));

        Uin storedIdentity = new Uin();
        storedIdentity.setUinData(mapper.writeValueAsBytes(Map.of(
                "email", "test@example.com",
                "verifiedAttributes", metadata)));

        IdResponseDTO identity = ReflectionTestUtils.invokeMethod(
                proxy, "constructIdResponse", "identity.read", storedIdentity, null);
        ResponseDTO response = identity.getResponse();
        assertEquals(List.of("email", "email"), response.getVerifiedAttributes());
        assertFalse(mapper.valueToTree(response).has("verifiedAttributesMetadata"));

        Source source = new Source();
        source.setAttribute("verifiedAttributes");
        AllowedKycDto attribute = new AllowedKycDto();
        attribute.setAttributeName("verifiedAttributes");
        attribute.setSource(List.of(source));
        PolicyAttributesDto policyAttributes = new PolicyAttributesDto();
        policyAttributes.setShareableAttributes(List.of(attribute));
        PartnerCredentialTypePolicyDto policy = new PartnerCredentialTypePolicyDto();
        policy.setPolicies(policyAttributes);

        CredentialServiceRequestDto request = new CredentialServiceRequestDto();
        request.setAdditionalData(new HashMap<>());

        assertEquals(metadata, provider.prepareSharableAttributes(identity, policy, request).get(attribute));

        request.setSharableAttributes(List.of("phone"));
        assertFalse(provider.prepareSharableAttributes(identity, policy, request).containsKey(attribute));

        request.setSharableAttributes(null);
        policyAttributes.setShareableAttributes(List.of());
        assertFalse(provider.prepareSharableAttributes(identity, policy, request).containsKey(attribute));

        policyAttributes.setShareableAttributes(List.of(attribute));
        response.setVerifiedAttributesMetadata(null);
        assertFalse(provider.prepareSharableAttributes(identity, policy, request).containsKey(attribute));

        response.setVerifiedAttributesMetadata(List.of());
        assertFalse(provider.prepareSharableAttributes(identity, policy, request).containsKey(attribute));
    }
}
