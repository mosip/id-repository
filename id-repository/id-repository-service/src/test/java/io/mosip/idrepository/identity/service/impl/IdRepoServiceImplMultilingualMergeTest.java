package io.mosip.idrepository.identity.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.skyscreamer.jsonassert.JSONCompare;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.skyscreamer.jsonassert.JSONCompareResult;
import org.springframework.test.util.ReflectionTestUtils;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;

import io.mosip.idrepository.identity.entity.IdentityUpdateTracker;
import io.mosip.idrepository.identity.repository.IdentityUpdateTrackerRepo;

/**
 * Regression tests for multilingual field merging in {@link IdRepoServiceImpl#updateJsonObject}.
 */
class IdRepoServiceImplMultilingualMergeTest {

	private IdRepoServiceImpl service;
	private IdentityUpdateTrackerRepo trackerRepo;

	@BeforeEach
	void setUp() {
		service = new IdRepoServiceImpl();
		trackerRepo = mock(IdentityUpdateTrackerRepo.class);
		when(trackerRepo.findById(anyString())).thenReturn(Optional.empty());
		when(trackerRepo.save(any(IdentityUpdateTracker.class))).thenAnswer(inv -> inv.getArgument(0));
		ReflectionTestUtils.setField(service, "identityUpdateTracker", trackerRepo);
		ReflectionTestUtils.setField(service, "mapper", new ObjectMapper());
	}

	@Test
	void updateJsonObject_replacesSuppliedAraAndEngAddressLine1AndPreservesOmittedLanguage() throws Exception {
		String dbJson = """
				{
				  "addressLine1": [
				    {"language": "ara", "value": "العنوان القديم"},
				    {"language": "eng", "value": "Old Street 1"},
				    {"language": "fra", "value": "Ancienne Rue 1"}
				  ]
				}
				""";
		String inputJson = """
				{
				  "addressLine1": [
				    {"language": "ara", "value": "العنوان الجديد"},
				    {"language": "eng", "value": "New Street 2"}
				  ]
				}
				""";

		DocumentContext dbData = JsonPath.parse(dbJson);
		DocumentContext inputData = JsonPath.parse(inputJson);
		JSONCompareResult diff = JSONCompare.compareJSON(inputData.jsonString(), dbData.jsonString(),
				JSONCompareMode.LENIENT);

		service.updateJsonObject("123_hash", inputData, dbData, diff, false);

		@SuppressWarnings("unchecked")
		List<Map<String, Object>> merged = dbData.read("$.addressLine1", List.class);
		assertEquals(3, merged.size());
		assertEquals("العنوان الجديد", valueForLanguage(merged, "ara"));
		assertEquals("New Street 2", valueForLanguage(merged, "eng"));
		assertEquals("Ancienne Rue 1", valueForLanguage(merged, "fra"));
	}

	@Test
	void updateJsonObject_addsNewLanguageAndKeepsStoredValueWhenRequestValueIsNull() throws Exception {
		String dbJson = """
				{
				  "addressLine1": [
				    {"language": "eng", "value": "Old Street 1"}
				  ]
				}
				""";
		String inputJson = """
				{
				  "addressLine1": [
				    {"language": "eng", "value": null},
				    {"language": "ara", "value": "العنوان الجديد"}
				  ]
				}
				""";

		DocumentContext dbData = JsonPath.parse(dbJson);
		DocumentContext inputData = JsonPath.parse(inputJson);
		JSONCompareResult diff = JSONCompare.compareJSON(inputData.jsonString(), dbData.jsonString(),
				JSONCompareMode.LENIENT);

		service.updateJsonObject("123_hash", inputData, dbData, diff, false);

		@SuppressWarnings("unchecked")
		List<Map<String, Object>> merged = dbData.read("$.addressLine1", List.class);
		assertEquals(2, merged.size());
		assertEquals("Old Street 1", valueForLanguage(merged, "eng"));
		assertEquals("العنوان الجديد", valueForLanguage(merged, "ara"));
	}

	private String valueForLanguage(List<Map<String, Object>> entries, String language) {
		return entries.stream()
				.filter(e -> language.equalsIgnoreCase(String.valueOf(e.get("language"))))
				.map(e -> String.valueOf(e.get("value")))
				.findFirst()
				.orElse(null);
	}
}
