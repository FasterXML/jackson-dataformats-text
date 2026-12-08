package tools.jackson.dataformat.yaml.deser;

import java.util.*;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.dataformat.yaml.ModuleTestBase;
import tools.jackson.dataformat.yaml.YAMLMapper;

import static org.junit.jupiter.api.Assertions.*;

public class SetDeser317Test extends ModuleTestBase
{
    private final YAMLMapper MAPPER = newObjectMapper();

    @Test
    public void testBlockAndFlowSetsInMap() throws Exception
    {
        final String yaml =
                "A: !!set\n" +
                "  ? A:A\n" +
                "  ? A:B\n" +
                "B: !!set {B:A:, B:B:}\n";

        Map<String, Set<String>> result = MAPPER.readValue(yaml,
                new TypeReference<Map<String, Set<String>>>() {});

        assertEquals(Set.of("A:A", "A:B"), result.get("A"));
        assertEquals(Set.of("B:A", "B:B"), result.get("B"));
    }

    @Test
    public void testEmptyAndExplicitNullSets() throws Exception
    {
        Set<String> empty = MAPPER.readValue("!!set {}",
                new TypeReference<Set<String>>() {});
        assertTrue(empty.isEmpty());

        Set<String> explicitNulls = MAPPER.readValue("!!set {a: null, b: ~, c: !!null ''}",
                new TypeReference<Set<String>>() {});
        assertEquals(Set.of("a", "b", "c"), explicitNulls);
    }

    @Test
    public void testTypedAndNestedSets() throws Exception
    {
        Set<Integer> ints = MAPPER.readValue("!!set\n? 1\n? 2\n? 3\n",
                new TypeReference<Set<Integer>>() {});
        assertEquals(Set.of(1, 2, 3), ints);

        List<Set<String>> nested = MAPPER.readValue(
                "!!set\n? !!set {x, y}\n? !!set {z}\n",
                new TypeReference<List<Set<String>>>() {});
        assertEquals(List.of(Set.of("x", "y"), Set.of("z")), nested);

        List<Map<String, Integer>> mapElements = MAPPER.readValue(
                "!!set\n? {a: 1}\n? {b: 2}\n",
                new TypeReference<List<Map<String, Integer>>>() {});
        assertEquals(List.of(Map.of("a", 1), Map.of("b", 2)), mapElements);
    }

    @Test
    public void testStreamingTokensForSet() throws Exception
    {
        try (JsonParser p = MAPPER.createParser("!!set {one, two}")) {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            assertToken(JsonToken.VALUE_STRING, p.nextToken());
            assertEquals("one", p.getString());
            assertToken(JsonToken.VALUE_STRING, p.nextToken());
            assertEquals("two", p.getString());
            assertToken(JsonToken.END_ARRAY, p.nextToken());
            assertNull(p.nextToken());
        }
    }

    @Test
    public void testNonNullSetValueRejected()
    {
        assertThrows(StreamReadException.class, () ->
                MAPPER.readValue("!!set {a: 1}", new TypeReference<Set<String>>() {}));
    }
}
