package tools.jackson.dataformat.yaml;

import java.io.*;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.exc.StreamConstraintsException;

import static org.junit.jupiter.api.Assertions.*;

// [dataformats-text#834, #836] Non-default alias limits must survive JDK serialization.
public class AnchorReplayLimitsJDKSerializationTest extends ModuleTestBase
{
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
