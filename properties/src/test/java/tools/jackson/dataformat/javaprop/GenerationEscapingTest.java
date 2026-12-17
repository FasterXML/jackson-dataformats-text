package tools.jackson.dataformat.javaprop;

import java.util.HashMap;
import java.util.Map;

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
}
