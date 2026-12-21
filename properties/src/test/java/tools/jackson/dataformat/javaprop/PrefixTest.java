package tools.jackson.dataformat.javaprop;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;


public class PrefixTest extends ModuleTestBase
{
    private final JavaPropsMapper MAPPER = newPropertiesMapper();

    @Test
    public void testPrefixParsing() throws Exception {
        final String INPUT = "org.o1.firstName=Bob\n"
                +"org.o1.lastName=Palmer\n"
                +"org.o2.firstName=Alice\n"
                +"org.o2.lastName=Black\n"
                +"junk=AQIDBA==\n";
        FiveMinuteUser result1 = _mapFrom(MAPPER.reader(JavaPropsSchema.emptySchema().withPrefix("org.o1")), INPUT, FiveMinuteUser.class, false);
        assertEquals("Bob", result1.firstName);
        assertEquals("Palmer", result1.lastName);
        FiveMinuteUser result2 = _mapFrom(MAPPER.reader(JavaPropsSchema.emptySchema().withPrefix("org.o2")), INPUT, FiveMinuteUser.class, false);
        assertEquals("Alice", result2.firstName);
        assertEquals("Black", result2.lastName);
    }

    private static final String PREFIX_FILTER_INPUT =
            "org.o1.firstName=Bob\norg.o2.firstName=Alice\njunk=AQIDBA==\n";

    // Prefix does not depend on path separator or index marker, so it has to be
    // honored for every splitter type, not just the default one that has both
    @Test
    public void testPrefixParsingWithoutIndexMarker() throws Exception {
        _verifyPrefixFiltered(JavaPropsSchema.emptySchema()
                        .withPrefix("org.o1")
                        .withoutIndexMarker(),
                PREFIX_FILTER_INPUT);
    }

    @Test
    public void testPrefixParsingWithMultiCharPathSeparator() throws Exception {
        _verifyPrefixFiltered(JavaPropsSchema.emptySchema()
                        .withPrefix("org/o1")
                        .withPathSeparator("//")
                        .withoutIndexMarker(),
                "org/o1//firstName=Bob\norg/o2//firstName=Alice\njunk=AQIDBA==\n");
    }

    // With no path separator the prefix is used as-is (same as on generation side)
    @Test
    public void testPrefixParsingWithoutPathSeparator() throws Exception {
        _verifyPrefixFiltered(JavaPropsSchema.emptySchema()
                        .withPrefix("org.o1.")
                        .withoutPathSeparator(),
                PREFIX_FILTER_INPUT);
    }

    @Test
    public void testPrefixParsingWithoutSeparatorOrIndexMarker() throws Exception {
        _verifyPrefixFiltered(JavaPropsSchema.emptySchema()
                        .withPrefix("org.o1.")
                        .withoutPathSeparator()
                        .withoutIndexMarker(),
                PREFIX_FILTER_INPUT);
    }

    // Root-level array with index markers but no path separator: after prefix
    // is removed, key is just the index marker, which must index root value
    // itself (and not a property with empty name)
    @Test
    public void testPrefixRootArrayWithoutPathSeparator() throws Exception {
        JavaPropsSchema schema = JavaPropsSchema.emptySchema()
                .withPrefix("p")
                .withoutPathSeparator()
                .withWriteIndexUsingMarkers(true);
        String props = MAPPER.writer(schema).writeValueAsString(Arrays.asList("a", "b"));
        assertEquals("p[1]=a\np[2]=b\n", props);
        assertEquals(Arrays.asList("a", "b"),
                _mapFrom(MAPPER.reader(schema), props + "junk[1]=x\n", List.class, false));
    }

    private void _verifyPrefixFiltered(JavaPropsSchema schema, String input) throws Exception {
        Map<?,?> result = _mapFrom(MAPPER.reader(schema), input, Map.class, false);
        assertEquals(Collections.singletonMap("firstName", "Bob"), result);
    }

    @Test
    public void testPrefixGeneration() throws Exception
    {
        FiveMinuteUser input = new FiveMinuteUser("Bob", "Palmer", true, Gender.MALE,
                new byte[] { 1, 2, 3, 4 });
        String output = MAPPER.writer(JavaPropsSchema.emptySchema().withPrefix("org.o1")).writeValueAsString(input);
        assertEquals("org.o1.firstName=Bob\n"
                +"org.o1.lastName=Palmer\n"
                +"org.o1.gender=MALE\n"
                +"org.o1.verified=true\n"
                +"org.o1.userImage=AQIDBA==\n"
                ,output);
        {
            Properties props = MAPPER.writeValueAsProperties(input, JavaPropsSchema.emptySchema().withPrefix("org.o1"));
            assertEquals(5, props.size());
            assertEquals("true", props.get("org.o1.verified"));
            assertEquals("MALE", props.get("org.o1.gender"));
        }
        {
            Map<String, String> map = MAPPER.writeValueAsMap(input,
                    JavaPropsSchema.emptySchema().withPrefix("org.o1"));
            assertEquals(5, map.size());
            assertEquals("true", map.get("org.o1.verified"));
            assertEquals("MALE", map.get("org.o1.gender"));
        }
    }
}
