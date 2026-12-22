package com.fasterxml.jackson.dataformat.yaml.constraints;

import java.io.*;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.exc.StreamConstraintsException;
import com.fasterxml.jackson.dataformat.yaml.ModuleTestBase;
import com.fasterxml.jackson.dataformat.yaml.YAMLAnchorReplayingFactory;
import com.fasterxml.jackson.dataformat.yaml.YAMLAnchorReplayingFactoryBuilder;
import com.fasterxml.jackson.dataformat.yaml.YAMLAnchorReplayingParser;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for configuring limits of {@link YAMLAnchorReplayingParser} via
 * {@link YAMLAnchorReplayingFactoryBuilder}.
 */
public class AnchorReplayLimitsConfigTest
    extends ModuleTestBase
{
    // 3 anchored scalars
    private final static String DOC_3_REFS =
            "a: &a 1\nb: &b 2\nc: &c 3\n";

    // anchored sequence of 8 events (6 items, start and end)
    private final static String DOC_8_EVENTS =
            "a: &a [1, 2, 3, 4, 5, 6]\n";

    // anchored sequence of 4 events, replayed 3 times: adds 3 events each time, 9 in total
    private final static String DOC_9_REPLAYED =
            "a: &a [1, 2]\nb: [*a, *a, *a]\n";

    private int _readAll(YAMLFactory f, String doc) throws Exception {
        int count = 0;
        try (JsonParser p = f.createParser(doc)) {
            while (p.nextToken() != null) {
                ++count;
            }
        }
        return count;
    }

    /*
    /**********************************************************************
    /* Defaults
    /**********************************************************************
     */

    @Test
    public void testDefaults() throws Exception
    {
        YAMLAnchorReplayingFactoryBuilder b = YAMLAnchorReplayingFactory.builder();
        assertEquals(YAMLAnchorReplayingParser.MAX_EVENTS, b.maxEvents());
        assertEquals(YAMLAnchorReplayingParser.MAX_REFS, b.maxRefs());
        assertEquals(YAMLAnchorReplayingParser.MAX_REPLAYED_EVENTS, b.maxReplayedEvents());

        // and factory built is of the right type, works
        YAMLAnchorReplayingFactory f = b.build();
        assertEquals(22, _readAll(f, DOC_9_REPLAYED));
    }

    /*
    /**********************************************************************
    /* Lowering limits
    /**********************************************************************
     */

    @Test
    public void testLowerMaxRefs() throws Exception
    {
        // at limit: fine
        _readAll(YAMLAnchorReplayingFactory.builder().maxRefs(3).build(), DOC_3_REFS);

        try {
            _readAll(YAMLAnchorReplayingFactory.builder().maxRefs(2).build(), DOC_3_REFS);
            fail("Should not pass");
        } catch (StreamConstraintsException e) {
            assertEquals("too many references in the document: 3 exceeds the maximum allowed"
                    +" (2, see `YAMLAnchorReplayingFactoryBuilder.maxRefs()`)",
                    e.getMessage());
        }
    }

    @Test
    public void testLowerMaxEvents() throws Exception
    {
        _readAll(YAMLAnchorReplayingFactory.builder().maxEvents(8).build(), DOC_8_EVENTS);

        try {
            _readAll(YAMLAnchorReplayingFactory.builder().maxEvents(7).build(), DOC_8_EVENTS);
            fail("Should not pass");
        } catch (StreamConstraintsException e) {
            assertEquals("too many events to replay: 8 exceeds the maximum allowed"
                    +" (7, see `YAMLAnchorReplayingFactoryBuilder.maxEvents()`)",
                    e.getMessage());
        }
    }

    @Test
    public void testLowerMaxReplayedEvents() throws Exception
    {
        _readAll(YAMLAnchorReplayingFactory.builder().maxReplayedEvents(9).build(),
                DOC_9_REPLAYED);

        try {
            _readAll(YAMLAnchorReplayingFactory.builder().maxReplayedEvents(8).build(),
                    DOC_9_REPLAYED);
            fail("Should not pass");
        } catch (StreamConstraintsException e) {
            assertEquals("too many events replayed for aliases: 9 exceeds the maximum allowed"
                    +" (8, see `YAMLAnchorReplayingFactoryBuilder.maxReplayedEvents()`)",
                    e.getMessage());
        }
    }

    // 0 is allowed: no expansion at all, but aliases to scalars add nothing
    @Test
    public void testZeroMaxReplayedEvents() throws Exception
    {
        YAMLAnchorReplayingFactory f = YAMLAnchorReplayingFactory.builder()
                .maxReplayedEvents(0).build();
        assertEquals(10, _readAll(f, "a: &a 1\nb: [*a, *a, *a]\n"));
        try {
            _readAll(f, DOC_9_REPLAYED);
            fail("Should not pass");
        } catch (StreamConstraintsException e) {
            verifyException(e, "too many events replayed for aliases: 3 exceeds");
        }
    }

    /*
    /**********************************************************************
    /* Raising limits
    /**********************************************************************
     */

    @Test
    public void testRaiseMaxRefs() throws Exception
    {
        final int COUNT = YAMLAnchorReplayingParser.MAX_REFS + 1;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < COUNT; ++i) {
            sb.append("k").append(i).append(": &a").append(i).append(" 1\n");
        }
        YAMLAnchorReplayingFactory f = YAMLAnchorReplayingFactory.builder()
                .maxRefs(COUNT).build();
        assertEquals(2 + 2 * COUNT, _readAll(f, sb.toString()));
    }

    @Test
    public void testRaiseMaxEvents() throws Exception
    {
        final int COUNT = YAMLAnchorReplayingParser.MAX_EVENTS + 10;
        StringBuilder sb = new StringBuilder("big: &big [");
        for (int i = 0; i < COUNT; ++i) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(i);
        }
        // and replay once to see limit applies to that part too
        sb.append("]\ncopy: *big\n");
        YAMLAnchorReplayingFactory f = YAMLAnchorReplayingFactory.builder()
                .maxEvents(COUNT + 2).build();
        assertEquals(4 + 2 * (COUNT + 2), _readAll(f, sb.toString()));
    }

    @Test
    public void testRaiseMaxReplayedEvents() throws Exception
    {
        // Same as with `AnchorReplayLimitsTest.testTooManyReplayedEvents()`
        final int ITEMS = YAMLAnchorReplayingParser.MAX_EVENTS - 10;
        final int PER_ALIAS = ITEMS + 1;
        final int ALIASES = YAMLAnchorReplayingParser.MAX_REPLAYED_EVENTS / PER_ALIAS + 1;
        StringBuilder sb = new StringBuilder("a: &a [");
        for (int i = 0; i < ITEMS; ++i) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('x');
        }
        sb.append("]\nb: [");
        for (int i = 0; i < ALIASES; ++i) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append("*a");
        }
        sb.append("]\n");
        YAMLAnchorReplayingFactory f = YAMLAnchorReplayingFactory.builder()
                .maxReplayedEvents(ALIASES * PER_ALIAS).build();
        // root Object, 2 names, Array of aliases; anchored Array itself and its copies
        assertEquals(6 + (1 + ALIASES) * (ITEMS + 2), _readAll(f, sb.toString()));
    }

    /*
    /**********************************************************************
    /* Validation
    /**********************************************************************
     */

    @Test
    public void testNegativeLimitsRejected() throws Exception
    {
        YAMLAnchorReplayingFactoryBuilder b = YAMLAnchorReplayingFactory.builder();
        try {
            b.maxEvents(-1);
            fail("Should not pass");
        } catch (IllegalArgumentException e) {
            verifyException(e, "Cannot set `maxEvents` to a negative value (-1)");
        }
        try {
            b.maxRefs(-1);
            fail("Should not pass");
        } catch (IllegalArgumentException e) {
            verifyException(e, "Cannot set `maxRefs` to a negative value (-1)");
        }
        try {
            b.maxReplayedEvents(-1);
            fail("Should not pass");
        } catch (IllegalArgumentException e) {
            verifyException(e, "Cannot set `maxReplayedEvents` to a negative value (-1)");
        }
    }

    /*
    /**********************************************************************
    /* Retaining settings
    /**********************************************************************
     */

    @Test
    public void testSettingsRetainedByCopy() throws Exception
    {
        YAMLAnchorReplayingFactory f = YAMLAnchorReplayingFactory.builder()
                .maxEvents(7).maxRefs(2).maxReplayedEvents(8).build();
        _verifyLowLimits(f.copy());
    }

    @Test
    public void testSettingsRetainedByRebuild() throws Exception
    {
        YAMLAnchorReplayingFactory f = YAMLAnchorReplayingFactory.builder()
                .maxEvents(7).maxRefs(2).maxReplayedEvents(8).build();
        YAMLAnchorReplayingFactoryBuilder b = f.rebuild();
        assertEquals(7, b.maxEvents());
        assertEquals(2, b.maxRefs());
        assertEquals(8, b.maxReplayedEvents());
        _verifyLowLimits(b.build());

        // and may be changed again
        _readAll(b.maxRefs(3).build(), DOC_3_REFS);
    }

    @Test
    public void testSettingsRetainedByJDKSerialization() throws Exception
    {
        YAMLAnchorReplayingFactory f = YAMLAnchorReplayingFactory.builder()
                .maxEvents(7).maxRefs(2).maxReplayedEvents(8).build();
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
        _verifyLowLimits((YAMLAnchorReplayingFactory) ob);
    }

    // Verifies limits of 7 events, 2 refs, 8 replayed events
    private void _verifyLowLimits(YAMLFactory f) throws Exception
    {
        assertEquals(YAMLAnchorReplayingFactory.class, f.getClass());
        try {
            _readAll(f, DOC_8_EVENTS);
            fail("Should not pass");
        } catch (StreamConstraintsException e) {
            verifyException(e, "too many events to replay: 8 exceeds the maximum allowed (7,");
        }
        try {
            _readAll(f, DOC_3_REFS);
            fail("Should not pass");
        } catch (StreamConstraintsException e) {
            verifyException(e, "too many references in the document: 3 exceeds the maximum allowed (2,");
        }
        try {
            _readAll(f, DOC_9_REPLAYED);
            fail("Should not pass");
        } catch (StreamConstraintsException e) {
            verifyException(e, "too many events replayed for aliases: 9 exceeds the maximum allowed (8,");
        }
    }
}
