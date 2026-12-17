package io.mosip.idrepository.pipeline;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import java.util.Map;

import org.junit.After;
import org.junit.Test;

public class InProcessIdentityClientCacheKeyTest {

	@After
	public void clear() {
		CredentialPipelineContext.clear();
	}

	@Test
	public void buildIdentityCacheKeySortsFormats() {
		String key = InProcessIdentityClient.buildIdentityCacheKey("uin-1",
				Map.of("iris", "ISO19794_6", "finger", "ISO19794_4"));
		assertEquals("uin-1|finger=ISO19794_4&iris=ISO19794_6", key);
	}

	@Test
	public void uinAndHandleShareCacheWhenPipelineHasUin() {
		CredentialPipelineContext.set("plain-uin", "enc-uin", "CREATE");
		String uinKey = InProcessIdentityClient.buildIdentityCacheKey(
				CredentialPipelineContext.get().getPlainIndividualId(), Map.of("finger", "ISO19794_4"));
		String handleKey = InProcessIdentityClient.buildIdentityCacheKey(
				CredentialPipelineContext.get().getPlainIndividualId(), Map.of("finger", "ISO19794_4"));
		assertEquals(uinKey, handleKey);
		assertNotEquals(uinKey, InProcessIdentityClient.buildIdentityCacheKey("email@example.com",
				Map.of("finger", "ISO19794_4")));
	}
}
