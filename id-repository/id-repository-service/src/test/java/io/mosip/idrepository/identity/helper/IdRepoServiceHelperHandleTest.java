package io.mosip.idrepository.identity.helper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.test.util.ReflectionTestUtils;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.mosip.idrepository.core.dto.IdentityMapping;
import io.mosip.idrepository.core.repository.UinHashSaltRepo;
import io.mosip.idrepository.core.security.IdRepoSecurityManager;
import io.mosip.idrepository.identity.dto.HandleDto;
import io.mosip.kernel.core.util.CryptoUtil;

@RunWith(MockitoJUnitRunner.class)
public class IdRepoServiceHelperHandleTest {

	@InjectMocks
	private IdRepoServiceHelper helper;

	@Mock
	private IdRepoSecurityManager securityManager;

	@Mock
	private UinHashSaltRepo uinHashSaltRepo;

	@Before
	public void setUp() {
		ReflectionTestUtils.setField(helper, "mapper", new ObjectMapper());
		ReflectionTestUtils.setField(helper, "fieldIdHandlePostfixMapping", Map.of());

		IdentityMapping mapping = new IdentityMapping();
		IdentityMapping.Identity identity = new IdentityMapping.Identity();
		IdentityMapping.IDSchemaVersion version = new IdentityMapping.IDSchemaVersion();
		version.setValue("IDSchemaVersion");
		identity.setIDSchemaVersion(version);
		IdentityMapping.SelectedHandles selectedHandles = new IdentityMapping.SelectedHandles();
		selectedHandles.setValue("selectedHandles");
		identity.setSelectedHandles(selectedHandles);
		mapping.setIdentity(identity);
		ReflectionTestUtils.setField(helper, "identityMapping", mapping);

		@SuppressWarnings("unchecked")
		Map<String, List<String>> schemaHandles = (Map<String, List<String>>) ReflectionTestUtils
				.getField(IdRepoServiceHelper.class, "supportedHandlesInSchema");
		schemaHandles.put("0.1", List.of("phone", "email"));

		when(securityManager.getSaltKeyForHashOfId(any())).thenReturn(1);
		when(uinHashSaltRepo.retrieveSaltById(anyInt())).thenReturn(CryptoUtil.encodeToPlainBase64("salt".getBytes()));
		when(securityManager.hashwithSalt(any(), any())).thenReturn("hash");
	}

	@Test
	public void testStringAndListHandleValues() throws Exception {
		Map<String, Object> identity = new HashMap<>();
		identity.put("IDSchemaVersion", 0.1);
		identity.put("selectedHandles", List.of("phone", "email"));
		identity.put("phone", List.of("  911111111111", "  922222222222"));
		identity.put("email", "  User@Example.COM  ");
		Map<String, Object> request = Map.of("identity", identity);

		Map<String, List<HandleDto>> handles = helper.getSelectedHandles(request, null);

		assertEquals(2, handles.get("phone").size());
		assertEquals("911111111111@phone", handles.get("phone").get(0).getHandle());
		assertEquals("922222222222@phone", handles.get("phone").get(1).getHandle());
		assertEquals(1, handles.get("email").size());
		assertEquals("user@example.com@email", handles.get("email").get(0).getHandle());
	}

	@Test
	public void testTaggedHandleValues() throws Exception {
		Map<String, Object> phoneItem = new HashMap<>();
		phoneItem.put("value", "91111");
		phoneItem.put("tags", List.of("handle"));
		Map<String, Object> skipped = new HashMap<>();
		skipped.put("value", "90000");
		skipped.put("tags", List.of("other"));
		Map<String, Object> identity = new HashMap<>();
		identity.put("IDSchemaVersion", 0.1);
		identity.put("selectedHandles", List.of("phone"));
		identity.put("phone", List.of(phoneItem, skipped));
		Map<String, Object> request = Map.of("identity", identity);

		Map<String, List<HandleDto>> handles = helper.getSelectedHandles(request, null);

		assertEquals(1, handles.get("phone").size());
		assertEquals("91111@phone", handles.get("phone").get(0).getHandle());
	}

	@Test
	public void testSelectiveModeExcludesUntaggedSibling() throws Exception {
		// Design: any "handle" tag → only tagged values; untagged {value} is not a handle.
		Map<String, Object> tagged = new HashMap<>();
		tagged.put("value", "a@x.com");
		tagged.put("tags", List.of("handle"));
		Map<String, Object> untagged = new HashMap<>();
		untagged.put("value", "b@x.com");
		Map<String, Object> identity = new HashMap<>();
		identity.put("IDSchemaVersion", 0.1);
		identity.put("selectedHandles", List.of("email"));
		identity.put("email", List.of(tagged, untagged));
		Map<String, Object> request = Map.of("identity", identity);

		Map<String, List<HandleDto>> handles = helper.getSelectedHandles(request, null);

		assertEquals(1, handles.get("email").size());
		assertEquals("a@x.com@email", handles.get("email").get(0).getHandle());
	}

	@Test
	public void testSelectiveModeExcludesPlainStringSibling() throws Exception {
		Map<String, Object> tagged = new HashMap<>();
		tagged.put("value", "a@x.com");
		tagged.put("tags", List.of("handle"));
		Map<String, Object> identity = new HashMap<>();
		identity.put("IDSchemaVersion", 0.1);
		identity.put("selectedHandles", List.of("email"));
		identity.put("email", List.of(tagged, "plain@x.com"));
		Map<String, Object> request = Map.of("identity", identity);

		Map<String, List<HandleDto>> handles = helper.getSelectedHandles(request, null);

		assertEquals(1, handles.get("email").size());
		assertEquals("a@x.com@email", handles.get("email").get(0).getHandle());
	}

	@Test
	public void testDefaultModeAllValuesWhenNoHandleTag() throws Exception {
		Map<String, Object> first = new HashMap<>();
		first.put("value", "a@x.com");
		Map<String, Object> second = new HashMap<>();
		second.put("value", "b@x.com");
		second.put("tags", List.of("notification"));
		Map<String, Object> identity = new HashMap<>();
		identity.put("IDSchemaVersion", 0.1);
		identity.put("selectedHandles", List.of("email"));
		identity.put("email", List.of(first, second));
		Map<String, Object> request = Map.of("identity", identity);

		Map<String, List<HandleDto>> handles = helper.getSelectedHandles(request, null);

		assertEquals(2, handles.get("email").size());
		assertEquals("a@x.com@email", handles.get("email").get(0).getHandle());
		assertEquals("b@x.com@email", handles.get("email").get(1).getHandle());
	}

	@Test
	public void testDualHandleAndNotificationTags() throws Exception {
		Map<String, Object> dual = new HashMap<>();
		dual.put("value", "a@x.com");
		dual.put("tags", List.of("notification", "handle"));
		Map<String, Object> notifyOnly = new HashMap<>();
		notifyOnly.put("value", "b@x.com");
		notifyOnly.put("tags", List.of("notification"));
		Map<String, Object> identity = new HashMap<>();
		identity.put("IDSchemaVersion", 0.1);
		identity.put("selectedHandles", List.of("email"));
		identity.put("email", List.of(dual, notifyOnly));
		Map<String, Object> request = Map.of("identity", identity);

		Map<String, List<HandleDto>> handles = helper.getSelectedHandles(request, null);

		assertEquals(1, handles.get("email").size());
		assertEquals("a@x.com@email", handles.get("email").get(0).getHandle());
	}

	@Test
	public void testEmptyTagsTreatedAsDefaultMode() throws Exception {
		Map<String, Object> emptyTags = new HashMap<>();
		emptyTags.put("value", "a@x.com");
		emptyTags.put("tags", List.of());
		Map<String, Object> identity = new HashMap<>();
		identity.put("IDSchemaVersion", 0.1);
		identity.put("selectedHandles", List.of("email"));
		identity.put("email", List.of(emptyTags));
		Map<String, Object> request = Map.of("identity", identity);

		Map<String, List<HandleDto>> handles = helper.getSelectedHandles(request, null);

		assertEquals(1, handles.get("email").size());
		assertEquals("a@x.com@email", handles.get("email").get(0).getHandle());
	}

	@Test
	public void testHandleTagIsCaseSensitive() throws Exception {
		Map<String, Object> wrongCase = new HashMap<>();
		wrongCase.put("value", "a@x.com");
		wrongCase.put("tags", List.of("HANDLE"));
		Map<String, Object> identity = new HashMap<>();
		identity.put("IDSchemaVersion", 0.1);
		identity.put("selectedHandles", List.of("email"));
		identity.put("email", List.of(wrongCase));
		Map<String, Object> request = Map.of("identity", identity);

		Map<String, List<HandleDto>> handles = helper.getSelectedHandles(request, null);

		// No lowercase "handle" → default mode → value still registered.
		assertEquals(1, handles.get("email").size());
	}

	@Test
	public void testBlankValuesSkipped() throws Exception {
		Map<String, Object> blank = new HashMap<>();
		blank.put("value", "   ");
		blank.put("tags", List.of("handle"));
		Map<String, Object> ok = new HashMap<>();
		ok.put("value", "a@x.com");
		ok.put("tags", List.of("handle"));
		Map<String, Object> identity = new HashMap<>();
		identity.put("IDSchemaVersion", 0.1);
		identity.put("selectedHandles", List.of("email"));
		identity.put("email", List.of(blank, ok));
		Map<String, Object> request = Map.of("identity", identity);

		Map<String, List<HandleDto>> handles = helper.getSelectedHandles(request, null);

		assertEquals(1, handles.get("email").size());
		assertEquals("a@x.com@email", handles.get("email").get(0).getHandle());
	}

	@Test
	public void testKeepExistingOnPartialUpdate() throws Exception {
		HandleDto existing = new HandleDto("keep@phone", "1_hash");
		Map<String, List<HandleDto>> existingMap = Map.of("phone", List.of(existing));
		Map<String, Object> identity = new HashMap<>();
		identity.put("IDSchemaVersion", 0.1);
		identity.put("fullName", "Ada");
		Map<String, Object> request = Map.of("identity", identity);

		Map<String, List<HandleDto>> handles = helper.getSelectedHandles(request, existingMap);

		assertEquals(existing, handles.get("phone").get(0));
	}

	@Test
	public void testUpdateSelectedHandleFields() {
		Map<String, Object> identity = new HashMap<>();
		identity.put("selectedHandles", List.of("phone", "email"));
		Map<String, List<HandleDto>> accepted = new HashMap<>();
		accepted.put("phone", List.of(new HandleDto("a@phone", "h")));

		helper.updateSelectedHandleFields(identity, accepted);

		assertEquals(List.of("phone"), identity.get("selectedHandles"));
		assertTrue(((List<?>) identity.get("selectedHandles")).contains("phone"));
	}

	@Test
	public void testDiffHandlesForUpdate_unchangedFieldStaysOutOfInsertMap() {
		HandleDto existing = new HandleDto("a@email", "hash-a");
		Map<String, List<HandleDto>> requested = new HashMap<>();
		requested.put("email", List.of(new HandleDto("a@email", "hash-a")));
		requested.put("phone", List.of(new HandleDto("9@phone", "hash-p")));
		Map<String, List<HandleDto>> existingMap = Map.of("email", List.of(existing));

		List<String> deleted = new ArrayList<>();
		Map<String, List<HandleDto>> toAdd = helper.diffHandlesForUpdate(requested, existingMap, deleted::add);

		assertTrue(deleted.isEmpty());
		assertFalse(toAdd.containsKey("email")); // unchanged — do not re-insert
		assertEquals(1, toAdd.get("phone").size());
		// Full requested set still has both keys for selectedHandles rewrite
		assertEquals(2, requested.size());
		assertTrue(requested.containsKey("email"));
	}

	@Test
	public void testDiffHandlesForUpdate_marksDroppedHashDelete() {
		HandleDto oldHandle = new HandleDto("old@email", "hash-old");
		Map<String, List<HandleDto>> requested = Map.of("email",
				List.of(new HandleDto("new@email", "hash-new")));
		Map<String, List<HandleDto>> existingMap = Map.of("email", List.of(oldHandle));
		AtomicReference<String> deleted = new AtomicReference<>();

		Map<String, List<HandleDto>> toAdd = helper.diffHandlesForUpdate(requested, existingMap, deleted::set);

		assertEquals("hash-old", deleted.get());
		assertEquals(1, toAdd.get("email").size());
		assertEquals("hash-new", toAdd.get("email").get(0).getHandleHash());
	}

	@Test
	public void testDiffHandlesForUpdate_deselectedFieldDeletesAll() {
		HandleDto existing = new HandleDto("a@email", "hash-a");
		Map<String, List<HandleDto>> requested = new HashMap<>(); // email deselected
		Map<String, List<HandleDto>> existingMap = Map.of("email", List.of(existing));
		List<String> deleted = new ArrayList<>();

		Map<String, List<HandleDto>> toAdd = helper.diffHandlesForUpdate(requested, existingMap, deleted::add);

		assertEquals(List.of("hash-a"), deleted);
		assertTrue(toAdd.isEmpty());
	}

	@Test
	public void testMissingValueOnArrayHandleItems() throws Exception {
		Map<String, Object> onlyTags = new HashMap<>();
		onlyTags.put("tags", List.of("handle"));
		Map<String, Object> emptyValue = new HashMap<>();
		emptyValue.put("value", "  ");
		emptyValue.put("tags", List.of("notification"));
		Map<String, Object> identity = new HashMap<>();
		identity.put("IDSchemaVersion", 0.1);
		identity.put("selectedHandles", List.of("email"));
		identity.put("email", List.of(onlyTags, emptyValue));
		Map<String, Object> request = Map.of("identity", identity);

		List<String> missing = helper.findMissingHandleArrayItemValuePaths(request);

		assertEquals(List.of("identity/email/0/value", "identity/email/1/value"), missing);
	}

	@Test
	public void testPresentValueOnArrayHandleItems() throws Exception {
		Map<String, Object> item = new HashMap<>();
		item.put("value", "user@example.com");
		item.put("tags", List.of("handle"));
		Map<String, Object> identity = new HashMap<>();
		identity.put("IDSchemaVersion", 0.1);
		identity.put("selectedHandles", List.of("email"));
		identity.put("email", List.of(item));
		Map<String, Object> request = Map.of("identity", identity);

		assertTrue(helper.findMissingHandleArrayItemValuePaths(request).isEmpty());
	}

	@Test
	public void testToVerifiedAttributeNamesFlattensV2Metadata() throws Exception {
		ObjectMapper mapper = new ObjectMapper();
		assertEquals(List.of("fullName", "email"),
				IdRepoServiceHelper.toVerifiedAttributeNames(
						mapper.readTree("[\"fullName\",\"email\"]")));
		assertEquals(List.of("fullName", "dateOfBirth", "email"),
				IdRepoServiceHelper.toVerifiedAttributeNames(mapper.readTree("""
						[
						  {"trustFramework":"mosip","claims":["fullName","dateOfBirth"],"metadata":{}},
						  {"trustFramework":"mosip","claims":["email"],"metadata":{}}
						]
						""")));
		assertEquals(null, IdRepoServiceHelper.toVerifiedAttributeNames(null));
	}
}
