package tools.jackson.dataformat.yaml.deser;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.exc.StreamConstraintsException;
import tools.jackson.dataformat.yaml.ModuleTestBase;
import tools.jackson.dataformat.yaml.YAMLAnchorReplayingFactory;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies that limits of {@link YAMLAnchorReplayingFactory} ([dataformats-text#834])
 * are retained by JDK serialization ([dataformats-text#836]).
 */
public class AnchorReplayLimitsJDKSerializationTest extends ModuleTestBase
{
    @Test
    public void testSettingsRetainedByJDKSerialization() throws Exception
    {
        YAMLAnchorReplayingFactory f = jdkRoundTrip(YAMLAnchorReplayingFactory.builder()
                .maxRefs(2).build());
        try (JsonParser p = f.createParser(
                ObjectReadContext.empty(), "a: &a 1\nb: &b 2\nc: &c 3\n")) {
            while (p.nextToken() != null) { }
            fail("Should not pass");
        } catch (StreamConstraintsException e) {
            verifyException(e, "too many references in the document: 3 exceeds the maximum allowed (2,");
        }
    }
}
