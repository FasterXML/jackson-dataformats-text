package tools.jackson.dataformat.yaml;

import java.io.*;
import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.snakeyaml.engine.v2.api.LoadSettings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class JDKSerializabilityTest extends ModuleTestBase
{
    @Test
    public void testBuilderFactory() throws Exception {
        YAMLFactory factory = YAMLFactory.builder().build().rebuild().build();
        YAMLMapper mapper = serializeAndDeserialize(new YAMLMapper(factory));
        assertEquals(42, mapper.readValue("42", Object.class));
    }

    @Test
    public void testFailsafeSchema() throws Exception {
        YAMLFactory factory = YAMLFactory.builder().yamlSchema(YAMLSchema.FAILSAFE).build();
        YAMLMapper mapper = serializeAndDeserialize(new YAMLMapper(factory));
        assertEquals("42", mapper.readValue("42", Object.class));
    }

    @Test
    public void testCustomSettingsAreNotSilentlyDiscarded() {
        LoadSettings settings = LoadSettings.builder().setLabel("custom").build();
        YAMLFactory factory = YAMLFactory.builder().loadSettings(settings).build();
        assertSame(settings, factory.rebuild().loadSettings());
        assertThrows(NotSerializableException.class,
                () -> serializeAndDeserialize(new YAMLMapper(factory)));
    }

    @Test
    public void testApacheMapperWithModule() throws Exception {
        // very simple validation: should still work wrt serialization
        YAMLMapper unfrozenMapper = serializeAndDeserialize(new YAMLMapper());

        // and then simple verification that write+read still works

        Object input = _simpleData();
        byte[] encoded = unfrozenMapper.writeValueAsBytes(input);
        final Object result = unfrozenMapper.readerFor(Object.class)
                .readValue(encoded);
        assertEquals(result, input);

        // and also verify `rebuild()` works:
        YAMLMapper copy = unfrozenMapper.rebuild().build();
        assertNotSame(unfrozenMapper, copy);
        // with 3.x, factories are immutable so they need not be unshared:
        assertSame(unfrozenMapper.tokenStreamFactory(), copy.tokenStreamFactory());

        final Object result2 = copy.readerFor(Object.class)
                .readValue(encoded);
        assertEquals(input, result2);
    }

    private YAMLMapper serializeAndDeserialize(YAMLMapper mapper) throws Exception {
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        ObjectOutputStream outputStream = new ObjectOutputStream(byteArrayOutputStream);
        outputStream.writeObject(mapper);
        byte[] serializedBytes = byteArrayOutputStream.toByteArray();

        ByteArrayInputStream byteArrayInputStream = new ByteArrayInputStream(serializedBytes);
        ObjectInputStream inputStream = new ObjectInputStream(byteArrayInputStream);
        Object deserializedObject = inputStream.readObject();
        assertTrue(deserializedObject instanceof YAMLMapper);
        return (YAMLMapper) deserializedObject;
    }

    private Object _simpleData() {
        return Arrays.asList("foobar", 378, true);
    }
}
