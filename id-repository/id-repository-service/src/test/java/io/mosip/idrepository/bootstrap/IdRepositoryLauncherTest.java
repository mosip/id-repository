package io.mosip.idrepository.bootstrap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * Covers the productized MVEL JIT disable used before Spring Boot starts.
 */
public class IdRepositoryLauncherTest {

	private static final String MVEL_DISABLE_JIT = "mvel2.disable.jit";

	private String previous;

	@Before
	public void setUp() {
		previous = System.getProperty(MVEL_DISABLE_JIT);
		System.clearProperty(MVEL_DISABLE_JIT);
	}

	@After
	public void tearDown() {
		if (previous == null) {
			System.clearProperty(MVEL_DISABLE_JIT);
		} else {
			System.setProperty(MVEL_DISABLE_JIT, previous);
		}
	}

	@Test
	public void disableMvelJitIfUnsetSetsTrueWhenMissing() {
		assertNull(System.getProperty(MVEL_DISABLE_JIT));
		IdRepositoryLauncher.disableMvelJitIfUnset();
		assertEquals("true", System.getProperty(MVEL_DISABLE_JIT));
	}

	@Test
	public void disableMvelJitIfUnsetRespectsExplicitFalse() {
		System.setProperty(MVEL_DISABLE_JIT, "false");
		IdRepositoryLauncher.disableMvelJitIfUnset();
		assertEquals("false", System.getProperty(MVEL_DISABLE_JIT));
	}

	@Test
	public void disableMvelJitIfUnsetLeavesExplicitTrueUnchanged() {
		System.setProperty(MVEL_DISABLE_JIT, "true");
		IdRepositoryLauncher.disableMvelJitIfUnset();
		assertEquals("true", System.getProperty(MVEL_DISABLE_JIT));
	}
}
