package tools.jackson.dataformat.yaml.constraints;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.exc.StreamConstraintsException;
import tools.jackson.dataformat.yaml.ModuleTestBase;
import tools.jackson.dataformat.yaml.YAMLAnchorReplayingFactory;
import tools.jackson.dataformat.yaml.YAMLAnchorReplayingParser;
import tools.jackson.dataformat.yaml.YAMLFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Tests for the {@code MAX_xxx} limits of {@link YAMLAnchorReplayingParser}: exceeding one
 * must fail with a message naming both the count and the limit that was exceeded.
 */
public class AnchorReplayLimitsTest
    extends ModuleTestBase
{
    private final YAMLFactory FACTORY = new YAMLAnchorReplayingFactory();

    private int _readAll(String doc) throws Exception {
        return _readAll(FACTORY, doc);
    }

    // Reads the whole document, returns number of tokens
    static int _readAll(YAMLFactory f, String doc) throws Exception {
        int count = 0;
        try (JsonParser p = f.createParser(ObjectReadContext.empty(), doc)) {
            while (p.nextToken() != null) {
                ++count;
            }
        }
        return count;
    }

    @Test
    public void testTooManyReferences() throws Exception
    {
        // Each anchored scalar is remembered as a reference
        final int COUNT = YAMLAnchorReplayingParser.MAX_REFS + 1;
        try {
            _readAll(_anchoredScalars(COUNT));
            fail("Should not pass");
        } catch (StreamConstraintsException e) {
            assertEquals("too many references in the document: "+COUNT
                    +" exceeds the maximum allowed ("+YAMLAnchorReplayingParser.MAX_REFS
                    +", see `YAMLAnchorReplayingFactoryBuilder.maxRefs()`)",
                    e.getMessage());
        }
    }

    @Test
    public void testTooManyEventsToReplay() throws Exception
    {
        // One anchored sequence long enough that its recorded events exceed the limit
        final int COUNT = YAMLAnchorReplayingParser.MAX_EVENTS + 10;
        try {
            _readAll(_anchorAndAliases(COUNT, 0));
            fail("Should not pass");
        } catch (StreamConstraintsException e) {
            assertEquals("too many events to replay: "
                    +(YAMLAnchorReplayingParser.MAX_EVENTS + 1)
                    +" exceeds the maximum allowed ("+YAMLAnchorReplayingParser.MAX_EVENTS
                    +", see `YAMLAnchorReplayingFactoryBuilder.maxEvents()`)",
                    e.getMessage());
        }
    }

    @Test
    public void testTooManyReplayedEvents() throws Exception
    {
        // "Billion laughs": one anchored sequence just under MAX_EVENTS, then enough
        // aliases to it that the total replayed exceeds MAX_REPLAYED_EVENTS
        final int ITEMS = YAMLAnchorReplayingParser.MAX_EVENTS - 10;
        // added per alias: sequence start and end, plus items; minus one for alias itself
        final int PER_ALIAS = ITEMS + 1;
        final int ALIASES = YAMLAnchorReplayingParser.MAX_REPLAYED_EVENTS / PER_ALIAS + 1;
        try {
            _readAll(_anchorAndAliases(ITEMS, ALIASES));
            fail("Should not pass");
        } catch (StreamConstraintsException e) {
            assertEquals("too many events replayed for aliases: "+(ALIASES * PER_ALIAS)
                    +" exceeds the maximum allowed ("+YAMLAnchorReplayingParser.MAX_REPLAYED_EVENTS
                    +", see `YAMLAnchorReplayingFactoryBuilder.maxReplayedEvents()`)",
                    e.getMessage());
        }
    }

    // Limit is per document: a stream of documents, each within the limit, must pass
    // even if they replay more than MAX_REPLAYED_EVENTS in total
    @Test
    public void testReplayedEventsCountedPerDocument() throws Exception
    {
        final int ITEMS = YAMLAnchorReplayingParser.MAX_EVENTS - 10;
        final int PER_ALIAS = ITEMS + 1;
        // half of the limit for each document
        final int ALIASES = YAMLAnchorReplayingParser.MAX_REPLAYED_EVENTS / PER_ALIAS / 2;
        final String doc = "---\n" + _anchorAndAliases(ITEMS, ALIASES);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 5; ++i) {
            sb.append(doc);
        }
        _readAll(sb.toString());
    }

    // Aliases to scalars do not expand anything, so any number of them is fine
    @Test
    public void testScalarAliasesNotCounted() throws Exception
    {
        final int ALIASES = YAMLAnchorReplayingParser.MAX_REPLAYED_EVENTS + 10;
        StringBuilder sb = new StringBuilder("a: &a x\nb: [");
        for (int i = 0; i < ALIASES; ++i) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append("*a");
        }
        sb.append("]\n");
        // root Object, 2 names, anchored scalar, Array of aliased scalars
        assertEquals(ALIASES + 7, _readAll(sb.toString()));
    }

    // Document with given number of properties, each with an anchored scalar value
    static String _anchoredScalars(int count)
    {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < count; ++i) {
            sb.append("k").append(i).append(": &a").append(i).append(" 1\n");
        }
        return sb.toString();
    }

    // Document with one anchored sequence of given size, and given number of aliases to it
    static String _anchorAndAliases(int items, int aliases)
    {
        StringBuilder sb = new StringBuilder("a: &a [");
        for (int i = 0; i < items; ++i) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('x');
        }
        sb.append("]\nb: [");
        for (int i = 0; i < aliases; ++i) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append("*a");
        }
        sb.append("]\n");
        return sb.toString();
    }
}
