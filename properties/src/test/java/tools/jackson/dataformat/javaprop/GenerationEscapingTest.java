package tools.jackson.dataformat.javaprop;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class GenerationEscapingTest extends ModuleTestBase
{
    private final ObjectMapper MAPPER = newPropertiesMapper();

    @Test
    public void testKeyEscaping() throws Exception
    {
        Map<String,String> input = new HashMap<>();
        input.put("ns:key", "value");
        assertEquals("ns\\:key=value\n", MAPPER.writeValueAsString(input));

        input = new HashMap<>();
        input.put("combo key", "value");
        assertEquals("combo\\ key=value\n", MAPPER.writeValueAsString(input));

        input = new HashMap<>();
        input.put("combo\tkey", "value");
        assertEquals("combo\\tkey=value\n", MAPPER.writeValueAsString(input));
    }

    @Test
    public void testValueEscaping() throws Exception
    {
        /*
Properties props = new Properties();
props.put("ns:key", "value:foo=faa");
java.io.StringWriter sw = new java.io.StringWriter();
props.store(sw, null);
System.err.println("-> "+sw);
*/

        Map<String,String> input = new HashMap<>();
        input.put("key", "tab:\tTAB!");
        assertEquals("key=tab:\\tTAB!\n", MAPPER.writeValueAsString(input));

        input = new HashMap<>();
        input.put("key", "NUL=\0...");
        assertEquals("key=NUL=\\u0000...\n", MAPPER.writeValueAsString(input));

        input = new HashMap<>();
        input.put("key", "multi\nline");
        assertEquals("key=multi\\nline\n", MAPPER.writeValueAsString(input));
    }

    // A leading space in a value must be escaped, or it is lost when the content is
    // read back (leading whitespace after the separator is skipped). Spaces elsewhere
    // in a value need no escaping.
    @Test
    public void testLeadingSpaceValueEscaping() throws Exception
    {
        Map<String,String> input = new HashMap<>();
        input.put("key", " x");
        assertEquals("key=\\ x\n", MAPPER.writeValueAsString(input));

        // only the first space needs escaping; the rest are preserved as-is
        input = new HashMap<>();
        input.put("key", "  two");
        assertEquals("key=\\  two\n", MAPPER.writeValueAsString(input));

        // embedded and trailing spaces are not escaped
        input = new HashMap<>();
        input.put("key", "a b ");
        assertEquals("key=a b \n", MAPPER.writeValueAsString(input));

        // value that is only spaces
        input = new HashMap<>();
        input.put("key", " ");
        assertEquals("key=\\ \n", MAPPER.writeValueAsString(input));
    }

    // Leading space in value must survive a write/read round-trip
    @Test
    public void testLeadingSpaceValueRoundTrip() throws Exception
    {
        for (String value : new String[] { " x", "  two", " ", "   ", " a b " }) {
            Map<String,String> input = new HashMap<>();
            input.put("key", value);
            String doc = MAPPER.writeValueAsString(input);
            Map<?,?> result = MAPPER.readValue(doc, Map.class);
            assertEquals(value, result.get("key"),
                    "Leading space lost for value ["+value+"] via doc ["+doc.trim()+"]");
        }
    }

    // [dataformats-text#798]: path separator escape char (added for #169) must be
    // applied when writing too, so that output reads back with the same structure
    @Test
    public void testPathSeparatorEscaping() throws Exception
    {
        final JavaPropsSchema schema = JavaPropsSchema.emptySchema()
                .withPathSeparatorEscapeChar('~');
        Map<String,Object> input = new LinkedHashMap<>();
        input.put("x.y", "first");
        // escape char before separator in name: needs odd number of escapes
        input.put("a~.b", "second");
        // name ending in escape char, followed by nested content
        input.put("k~", Collections.singletonMap("c", "third"));
        input.put("list~", Arrays.asList("fourth", "fifth"));

        String props = MAPPER.writer(schema).writeValueAsString(input);
        assertEquals("x~.y=first\n"
                +"a~~~.b=second\n"
                +"k~~.c=third\n"
                +"list~~.1=fourth\n"
                +"list~~.2=fifth\n", props);
        Map<?,?> result = MAPPER.readerFor(Map.class).with(schema).readValue(props);
        assertEquals(input, result);
    }

    // Same for `Properties`-backed output, with backslash as escape char
    @Test
    public void testPathSeparatorEscapingToProperties() throws Exception
    {
        final JavaPropsSchema schema = JavaPropsSchema.emptySchema()
                .withPathSeparatorEscapeChar('\\');
        Map<String,Object> input = new LinkedHashMap<>();
        input.put("x.y", "first");
        input.put("k\\", Collections.singletonMap("c", "second"));

        JavaPropsMapper mapper = newPropertiesMapper();
        Properties props = mapper.writeValueAsProperties(input, schema);
        assertEquals("first", props.getProperty("x\\.y"));
        assertEquals("second", props.getProperty("k\\\\.c"));
        assertEquals(input, mapper.readPropertiesAs(props, schema, Map.class));

        // and when written as text, Properties escaping applies on top
        assertEquals("x\\\\.y=first\n"
                +"k\\\\\\\\.c=second\n", mapper.writer(schema).writeValueAsString(input));
    }

    // [dataformats-text#798]: escaping must also work for keys that contain index
    // markers, which are split differently when reading
    @Test
    public void testPathSeparatorEscapingWithIndexMarkers() throws Exception
    {
        final JavaPropsSchema schema = JavaPropsSchema.emptySchema()
                .withPathSeparatorEscapeChar('~')
                .withWriteIndexUsingMarkers(true);
        Map<String,Object> input = new LinkedHashMap<>();
        // name ending in escape char: doubled before separator...
        input.put("k~", Collections.singletonMap("arr", Arrays.asList("first", "second")));
        // ... but not before index marker
        input.put("list~", Arrays.asList("third"));
        input.put("arr", Arrays.asList(Collections.singletonMap("x.y", "fourth")));
        input.put("x.y", Collections.singletonMap("arr", Arrays.asList("fifth")));

        String props = MAPPER.writer(schema).writeValueAsString(input);
        assertEquals("k~~.arr[1]=first\n"
                +"k~~.arr[2]=second\n"
                +"list~[1]=third\n"
                +"arr[1].x~.y=fourth\n"
                +"x~.y.arr[1]=fifth\n", props);
        Map<?,?> result = MAPPER.readerFor(Map.class).with(schema).readValue(props);
        assertEquals(input, result);
    }

    // [dataformats-text#798]: and for names that contain start of index marker
    @Test
    public void testPathSeparatorEscapingWithMarkerInName() throws Exception
    {
        final JavaPropsSchema schema = JavaPropsSchema.emptySchema()
                .withPathSeparatorEscapeChar('~');
        Map<String,Object> input = new LinkedHashMap<>();
        input.put("a[b.c", "first");
        input.put("a[~", Collections.singletonMap("c", "second"));
        // even number of escape chars before separator: not escaped
        input.put("d[~~", Collections.singletonMap("e.f", "third"));

        String props = MAPPER.writer(schema).writeValueAsString(input);
        assertEquals("a[b~.c=first\n"
                +"a[~~.c=second\n"
                +"d[~~~~.e~.f=third\n", props);
        Map<?,?> result = MAPPER.readerFor(Map.class).with(schema).readValue(props);
        assertEquals(input, result);
    }
}
