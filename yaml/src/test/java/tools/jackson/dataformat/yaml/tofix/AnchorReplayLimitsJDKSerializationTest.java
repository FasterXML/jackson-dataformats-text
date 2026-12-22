package tools.jackson.dataformat.yaml.tofix;

import java.io.*;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.exc.StreamConstraintsException;
import tools.jackson.dataformat.yaml.ModuleTestBase;
import tools.jackson.dataformat.yaml.YAMLAnchorReplayingFactory;
import tools.jackson.dataformat.yaml.testutil.failure.JacksonTestFailureExpected;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Limits of {@link YAMLAnchorReplayingFactory} ([dataformats-text#834]) should be
 * retained by JDK serialization: but since 3.2, a factory constructed with
 * builder (which is the only way to change limits) cannot be JDK serialized at all,
 * as it holds on to non-serializable {@code LoadSettings}.
 */
public class AnchorReplayLimitsJDKSerializationTest extends ModuleTestBase
{
    @JacksonTestFailureExpected
    @Test
    public void testSettingsRetainedByJDKSerialization() throws Exception
    {
        YAMLAnchorReplayingFactory f = YAMLAnchorReplayingFactory.builder()
                .maxRefs(2).build();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(f);
        }
        Object ob;
        try (ObjectInputStream in = new ObjectInputStream(
                new ByteArrayInputStream(bytes.toByteArray()))) {
            ob = in.readObject();
        }
        assertEquals(YAMLAnchorReplayingFactory.class, ob.getClass());
        try (JsonParser p = ((YAMLAnchorReplayingFactory) ob).createParser(
                ObjectReadContext.empty(), "a: &a 1\nb: &b 2\nc: &c 3\n")) {
            while (p.nextToken() != null) { }
            fail("Should not pass");
        } catch (StreamConstraintsException e) {
            verifyException(e, "too many references in the document: 3 exceeds the maximum allowed (2,");
        }
    }
}
