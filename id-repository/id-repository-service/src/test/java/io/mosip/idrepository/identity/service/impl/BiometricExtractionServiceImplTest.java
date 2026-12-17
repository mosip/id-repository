package io.mosip.idrepository.identity.service.impl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import io.mosip.idrepository.identity.helper.BioExtractionHelper;
import io.mosip.idrepository.identity.helper.ObjectStoreHelper;
import io.mosip.kernel.biometrics.entities.BIR;
import io.mosip.kernel.biometrics.spi.CbeffUtil;

@RunWith(MockitoJUnitRunner.class)
public class BiometricExtractionServiceImplTest {

	@Mock
	private ObjectStoreHelper objectStoreHelper;

	@Mock
	private BioExtractionHelper bioExractionHelper;

	@Mock
	private CbeffUtil cbeffUtil;

	@InjectMocks
	private BiometricExtractionServiceImpl service;

	@Test
	public void overlappingDraftRequestsShareOneExtraction() throws Exception {
		List<BIR> input = List.of(new BIR());
		List<BIR> extracted = List.of(new BIR());
		Map<String, String> formats = Map.of("finger.format", "mock-1.1");
		byte[] xml = {1};
		CountDownLatch extracting = new CountDownLatch(1);
		CountDownLatch finish = new CountDownLatch(1);
		when(bioExractionHelper.extractTemplates(input, formats)).thenAnswer(invocation -> {
			extracting.countDown();
			assertTrue(finish.await(5, TimeUnit.SECONDS));
			return extracted;
		});
		when(cbeffUtil.createXML(extracted)).thenReturn(xml);

		var executor = Executors.newSingleThreadExecutor();
		try {
			var first = executor.submit(() -> extractDraft(input).get(5, TimeUnit.SECONDS));
			assertTrue(extracting.await(5, TimeUnit.SECONDS));
			var second = extractDraft(input);
			assertFalse(second.isDone());
			finish.countDown();

			assertEquals(extracted, first.get(5, TimeUnit.SECONDS));
			assertEquals(extracted, second.get(5, TimeUnit.SECONDS));
			verify(bioExractionHelper).extractTemplates(input, formats);
			verify(objectStoreHelper).putDraftBiometricObject("draft-hash", "record.finger.mock-1.1", xml);
		} finally {
			finish.countDown();
			executor.shutdownNow();
		}
	}

	private CompletableFuture<List<BIR>> extractDraft(List<BIR> input) throws Exception {
		return service.extractTemplateDraft("draft-hash", "record.xml", "fingerExtractionFormat", "mock-1.1", input);
	}
}
