package tools.jackson.dataformat.yaml.ser;

import java.util.Collections;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.dataformat.yaml.ModuleTestBase;
import tools.jackson.dataformat.yaml.YAMLMapper;
import tools.jackson.dataformat.yaml.YAMLWriteFeature;

import static org.junit.jupiter.api.Assertions.assertEquals;

// for [dataformats-text#849]: property names that other YAML readers would not
// read back as the same plain scalar
public class NameQuoting849Test extends ModuleTestBase
{
    private final YAMLMapper MAPPER = newObjectMapper();

    private final YAMLMapper MINIMIZING_MAPPER = YAMLMapper.builder()
            .enable(YAMLWriteFeature.MINIMIZE_QUOTES)
            .build();

    // Plain `<<` is merge key in YAML 1.1
    @Test
    public void mergeKeyAsNameQuoted() throws Exception {
        _verifyName("<<", "\"<<\"");
    }

    // NEL is a line break in YAML 1.1
    @Test
    public void nextLineCharInNameEscaped() throws Exception {
        _verifyName("a\u0085b", "\"a\\Nb\"");
    }

    // But no over-quoting
    @ParameterizedTest
    @ValueSource(strings = { "<", "<<<", "a<<", "<<a", "a\u00A0b", "caf\u00E9" })
    public void similarNamesNotQuoted(String name) throws Exception {
        _verifyName(name, name);
    }

    // Only names can be merge keys
    @Test
    public void mergeKeyAsValueNotQuoted() throws Exception {
        assertEquals("---\na: <<\n",
                MINIMIZING_MAPPER.writeValueAsString(Collections.singletonMap("a", "<<")));
    }

    private void _verifyName(String name, String encoded) throws Exception
    {
        final Map<?,?> input = Collections.singletonMap(name, 1);
        for (YAMLMapper mapper : new YAMLMapper[] { MAPPER, MINIMIZING_MAPPER }) {
            final String doc = mapper.writeValueAsString(input);
            assertEquals("---\n" + encoded + ": 1\n", doc);
            assertEquals(input, mapper.readValue(doc, Map.class));
        }
    }
}
