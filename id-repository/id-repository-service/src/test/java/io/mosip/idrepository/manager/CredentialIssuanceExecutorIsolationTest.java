package io.mosip.idrepository.manager;

import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;

import org.junit.Test;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;

import io.mosip.idrepository.identity.config.IdRepoConfig;

/**
 * Guards the Dev1 email/phone failure mode: partner issuance must not share the extract pool.
 */
public class CredentialIssuanceExecutorIsolationTest {

	@Test
	public void credentialIssuanceExecutorBeanIsDeclaredSeparatelyFromExtractPool() throws Exception {
		Method issuance = IdRepoConfig.class.getMethod("credentialIssuanceExecutor");
		Method extract = IdRepoConfig.class.getMethod("taskExecutor");

		Bean issuanceBean = issuance.getAnnotation(Bean.class);
		Bean extractBean = extract.getAnnotation(Bean.class);
		assertTrue(Arrays.asList(issuanceBean.value()).contains("credentialIssuanceExecutor")
				|| Arrays.asList(issuanceBean.name()).contains("credentialIssuanceExecutor"));
		assertTrue(Arrays.asList(extractBean.value()).contains("withSecurityContext")
				|| Arrays.asList(extractBean.name()).contains("withSecurityContext"));

		Field field = CredentialServiceManager.class.getDeclaredField("credentialIssuanceExecutor");
		Qualifier qualifier = field.getAnnotation(Qualifier.class);
		assertTrue(qualifier != null && "credentialIssuanceExecutor".equals(qualifier.value()));
	}
}
