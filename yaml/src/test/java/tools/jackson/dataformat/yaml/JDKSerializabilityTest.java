package tools.jackson.dataformat.yaml;

import java.io.NotSerializableException;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

import org.snakeyaml.engine.v2.api.LoadSettings;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;

import static org.junit.jupiter.api.Assertions.*;

public class JDKSerializabilityTest extends ModuleTestBase
{
    @Test
    public void testApacheMapperWithModule() throws Exception {
        // very simple validation: should still work wrt serialization
        YAMLMapper unfrozenMapper = jdkRoundTrip(new YAMLMapper());

        // and then simple verification that write+read still works
        _verifyReadWrite(unfrozenMapper);

        // and also verify `rebuild()` works:
        YAMLMapper copy = unfrozenMapper.rebuild().build();
        assertNotSame(unfrozenMapper, copy);
        // with 3.x, factories are immutable so they need not be unshared:
        assertSame(unfrozenMapper.tokenStreamFactory(), copy.tokenStreamFactory());
        _verifyReadWrite(copy);
    }

    // [dataformats-text#836]: factory constructed with builder must be serializable too
    @Test
    public void testFactoryConstructedWithBuilder836() throws Exception
    {
        // note: `jdkRoundTrip()` verifies that type is retained
        for (YAMLFactory f : new YAMLFactory[] {
                new YAMLFactory(),
                YAMLFactory.builder().build(),
                new YAMLFactory().rebuild().build(),
                YAMLAnchorReplayingFactory.builder().build()
        }) {
            _verifyReadWrite(new YAMLMapper(jdkRoundTrip(f)));
        }
        _verifyReadWrite(jdkRoundTrip(new YAMLMapper(YAMLFactory.builder().build())));
    }

    // [dataformats-text#836]: schema must still be applied after deserialization
    @Test
    public void testFactoryWithSchemaRetained836() throws Exception
    {
        YAMLFactory f = YAMLFactory.builder()
                .yamlSchema(YAMLSchema.FAILSAFE)
                .build();
        // with "failsafe" schema all scalars are Strings
        _verifyFirstValue(f, JsonToken.VALUE_STRING);
        _verifyFirstValue(jdkRoundTrip(f), JsonToken.VALUE_STRING);
        // and should not be lost by rebuild() either
        _verifyFirstValue(jdkRoundTrip(f).rebuild().build(), JsonToken.VALUE_STRING);

        // and it should be possible to change schema via `rebuild()`
        YAMLFactory f2 = f.rebuild().yamlSchema(YAMLSchema.CORE).build();
        _verifyFirstValue(f2, JsonToken.VALUE_NUMBER_INT);
        _verifyFirstValue(jdkRoundTrip(f2), JsonToken.VALUE_NUMBER_INT);
    }

    // [dataformats-text#836]: explicit `LoadSettings` are not serializable (was not in
    // earlier versions either): must fail instead of settings being quietly dropped
    @Test
    public void testFactoryWithExplicitLoadSettings836() throws Exception
    {
        LoadSettings settings = LoadSettings.builder().setLabel("custom").build();
        YAMLFactory f = YAMLFactory.builder()
                .loadSettings(settings)
                .build();
        // explicit settings must be retained by `rebuild()`
        assertSame(settings, f.rebuild().loadSettings());
        assertThrows(NotSerializableException.class, () -> jdkRoundTrip(f));
    }

    private void _verifyReadWrite(YAMLMapper mapper) throws Exception {
        Object input = _simpleData();
        assertEquals(input, mapper.readerFor(Object.class)
                .readValue(mapper.writeValueAsBytes(input)));
    }

    private void _verifyFirstValue(YAMLFactory f, JsonToken exp) throws Exception {
        try (JsonParser p = f.createParser(ObjectReadContext.empty(), "123")) {
            assertEquals(exp, p.nextToken());
        }
    }

    private Object _simpleData() {
        return Arrays.asList("foobar", 378, true);
    }
}
