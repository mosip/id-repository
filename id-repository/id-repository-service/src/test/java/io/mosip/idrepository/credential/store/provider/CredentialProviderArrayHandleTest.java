package io.mosip.idrepository.credential.store.provider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.mosip.idrepository.core.dto.CredentialServiceRequestDto;
import io.mosip.idrepository.core.dto.IdResponseDTO;
import io.mosip.idrepository.core.dto.ResponseDTO;
import io.mosip.idrepository.credential.store.dto.AllowedKycDto;
import io.mosip.idrepository.credential.store.dto.PartnerCredentialTypePolicyDto;
import io.mosip.idrepository.credential.store.dto.PolicyAttributesDto;
import io.mosip.idrepository.credential.store.dto.Source;

/**
 * Credential formatting for list attributes without a language (array handles such as
 * {@code email: [{value, tags}]}). IDA stores a {@code "language": null} entry as the
 * string {@code "null"} and then drops the claim from kyc-exchange verified_claims, so
 * these values must be sent value-only.
 */
public class CredentialProviderArrayHandleTest {

    private CredentialProvider provider;

    @Before
    public void setUp() {
        provider = new CredentialProvider();
        ReflectionTestUtils.setField(provider, "env", new MockEnvironment());
    }

    @Test
    public void arrayHandleEmail_isSentValueOnly_withoutLanguageOrTags_keepingAllValues() throws Exception {
        Object email = List.of(
                Map.of("value", "a@x.com", "tags", List.of("handle")),
                Map.of("value", "b@x.com"));

        Object formatted = format("email", email);

        assertEquals(List.of(Map.of("value", "a@x.com"), Map.of("value", "b@x.com")), formatted);
        for (Object item : (List<?>) formatted) {
            assertEquals(Set.of("value"), ((Map<?, ?>) item).keySet());
        }
    }

    @Test
    public void arrayHandleEmail_skipsBlankAndMissingValues() throws Exception {
        Map<String, Object> noValue = new HashMap<>();
        noValue.put("tags", List.of("handle"));
        Object email = List.of(Map.of("value", " "), noValue, Map.of("value", "a@x.com"));

        assertEquals(List.of(Map.of("value", "a@x.com")), format("email", email));
    }

    @Test
    public void plainStringEmail_isUnchanged() throws Exception {
        assertEquals("a@x.com", format("email", "a@x.com"));
    }

    // Lists that carry a language keep using the existing per-language formatData path
    // (unchanged; it needs the MVEL formatting setup, so the routing decision is tested here).

    @Test
    public void multilingualList_isNotLanguageNeutral() {
        assertFalse(isLanguageNeutral(List.of(
                Map.of("language", "eng", "value", "MLE"),
                Map.of("language", "ara", "value", "MLE"))));
    }

    @Test
    public void mixedList_withSomeLanguages_isNotLanguageNeutral() {
        assertFalse(isLanguageNeutral(List.of(
                Map.of("language", "eng", "value", "MLE"),
                Map.of("value", "X"))));
    }

    @Test
    public void emptyOrStringList_isNotLanguageNeutral() {
        assertFalse(isLanguageNeutral(List.of()));
        assertFalse(isLanguageNeutral(List.of("a@x.com")));
    }

    @Test
    public void explicitNullLanguage_isLanguageNeutral() {
        Map<String, Object> item = new HashMap<>();
        item.put("language", null);
        item.put("value", "a@x.com");
        assertTrue(isLanguageNeutral(List.of(item)));
    }

    private static boolean isLanguageNeutral(List<?> values) {
        Boolean result = ReflectionTestUtils.invokeMethod(CredentialProvider.class, "isLanguageNeutralList", values);
        return Boolean.TRUE.equals(result);
    }

    private Object format(String attributeName, Object value) throws Exception {
        Map<String, Object> identity = new HashMap<>();
        identity.put(attributeName, value);
        ResponseDTO response = new ResponseDTO();
        // Round-trip through Jackson so lists/maps have the production shape
        // (ArrayList of LinkedHashMap), as when the identity is read from the DB.
        response.setIdentity(new ObjectMapper().convertValue(identity, Map.class));
        IdResponseDTO idResponse = new IdResponseDTO();
        idResponse.setResponse(response);

        Source source = new Source();
        source.setAttribute(attributeName);
        AllowedKycDto attribute = new AllowedKycDto();
        attribute.setAttributeName(attributeName);
        attribute.setSource(List.of(source));
        PolicyAttributesDto policyAttributes = new PolicyAttributesDto();
        policyAttributes.setShareableAttributes(List.of(attribute));
        PartnerCredentialTypePolicyDto policy = new PartnerCredentialTypePolicyDto();
        policy.setPolicies(policyAttributes);

        CredentialServiceRequestDto request = new CredentialServiceRequestDto();
        request.setAdditionalData(new HashMap<>());

        return provider.prepareSharableAttributes(idResponse, policy, request).get(attribute);
    }
}
