package com.fasterxml.jackson.dataformat.javaprop.constraints;

import java.io.UncheckedIOException;
import java.util.Collections;
import java.util.Map;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.core.exc.StreamConstraintsException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.javaprop.*;
import com.fasterxml.jackson.dataformat.javaprop.util.JPropNodeBuilder;

import static org.junit.jupiter.api.Assertions.*;

public class DeeplyNestedPropsReadWriteTest extends ModuleTestBase
{
    private final JavaPropsMapper PROPS_MAPPER_VANILLA = newPropertiesMapper();

    private final JavaPropsMapper PROPS_MAPPER_CONSTR = new JavaPropsMapper(
            JavaPropsFactory.builder()
            // Use higher limit for writing to simplify testing setup
                .streamReadConstraints(StreamReadConstraints.builder()
                    .maxNestingDepth(10).build())
                .streamWriteConstraints(StreamWriteConstraints.builder()
                        .maxNestingDepth(12).build())
            .build()
            );

    private final ObjectMapper PROPS_MAPPER_UNCONSTR = propertiesMapperBuilder(
            JavaPropsFactory.builder()
                .streamReadConstraints(StreamReadConstraints.builder()
                    .maxNestingDepth(Integer.MAX_VALUE).build())
            .build()
            ).build();

    private final static String READ_DEPTH_EXCEEDED_MSG =
            "Document nesting depth (11) exceeds the maximum allowed (10, from `StreamReadConstraints.getMaxNestingDepth()`)";

    @Test
    public void testDeepNestingRead() throws Exception
    {
        final String DOC = PROPS_MAPPER_CONSTR.writeValueAsString(createDeepNestedDoc(11));
        try (JsonParser p = PROPS_MAPPER_CONSTR.createParser(DOC)) {
            _testDeepNestingRead(p);
        }
    }

    private void _testDeepNestingRead(JsonParser p) throws Exception
    {
        try {
            while (p.nextToken() != null) { }
            fail("expected StreamConstraintsException");
        } catch (StreamConstraintsException e) {
            assertEquals(READ_DEPTH_EXCEEDED_MSG,
                    e.getMessage());
        }
    }
    
    @Test
    public void testDeepNestingWrite() throws Exception
    {
        final JsonNode docRoot = createDeepNestedDoc(13);
        try {
            PROPS_MAPPER_CONSTR.writeValueAsString(docRoot);
            fail("Should not pass");
        } catch (StreamConstraintsException e) {
            assertEquals("Document nesting depth (13) exceeds the maximum allowed (12, from `StreamWriteConstraints.getMaxNestingDepth()`)",
                    e.getMessage());
        }
    }
    
    @Test
    public void testDeeplyNestedReadVanilla() throws Exception {
        final int depth = 1500;
        final String doc = createDeepNestedString(depth);
        try (JsonParser p = PROPS_MAPPER_VANILLA.createParser(doc)) {
            while (p.nextToken() != null) { }
            fail("expected StreamConstraintsException");
        } catch (StreamConstraintsException e) {
            String exceptionPrefix = String.format("Document nesting depth (%d) exceeds the maximum allowed",
                    StreamReadConstraints.DEFAULT_MAX_DEPTH + 1);
            assertTrue(e.getMessage().startsWith(exceptionPrefix),
                    "unexpected exception message: " + e.getMessage());
        }
    }

    @Test
    public void testDeeplyNestedReadWithUnconstrainedMapper() throws Exception {
        final int depth = 1500;
        final String doc = createDeepNestedString(depth);
        try (JsonParser p = PROPS_MAPPER_UNCONSTR.createParser(doc)) {
            while (p.nextToken() != null) { }
        }
    }

    // Depth must be verified when building the tree, that is, before the first token
    // is exposed; and with all path splitter types

    @Test
    public void testMaxDepthWithDefaultSchema() throws Exception {
        _testMaxDepth(JavaPropsSchema.emptySchema(), "a", ".a");
    }

    @Test
    public void testMaxDepthWithIndexes() throws Exception {
        _testMaxDepth(JavaPropsSchema.emptySchema(), "a", "[1]");
    }

    @Test
    public void testMaxDepthWithPathOnly() throws Exception {
        _testMaxDepth(JavaPropsSchema.emptySchema().withoutIndexMarker(), "a", ".a");
    }

    @Test
    public void testMaxDepthWithPrefix() throws Exception {
        // Prefix is not part of the path
        _testMaxDepth(JavaPropsSchema.emptySchema().withPrefix("pre"), "pre.a", ".a");
    }

    @Test
    public void testMaxDepthWithEscapes() throws Exception {
        // NOTE: escape in the first segment, to force slower handling for all; doubled
        // since backslash is also the escape character of Properties format itself
        _testMaxDepth(JavaPropsSchema.emptySchema().withPathSeparatorEscapeChar('\\'),
                "a\\\\.b", ".a");
    }

    @Test
    public void testMaxDepthWithLongSeparator() throws Exception {
        _testMaxDepth(JavaPropsSchema.emptySchema().withoutIndexMarker()
                .withPathSeparator("->"), "a", "->a");
    }

    @Test
    public void testMaxDepthWithIndexOnly() throws Exception {
        _testMaxDepth(JavaPropsSchema.emptySchema().withoutPathSeparator(), "a", "[1]");
    }

    // Every segment is one nesting level, as the root value is an Object too
    private void _testMaxDepth(JavaPropsSchema schema, String first, String next)
        throws Exception
    {
        // At the limit: ok
        String doc = first + _repeat(next, 9) + "=value";
        int depth = 0;
        int maxDepth = 0;
        try (JsonParser p = PROPS_MAPPER_CONSTR.reader(schema).createParser(doc)) {
            JsonToken t;
            while ((t = p.nextToken()) != null) {
                if (t.isStructStart()) {
                    maxDepth = Math.max(maxDepth, ++depth);
                    assertEquals(depth, p.getParsingContext().getNestingDepth());
                } else if (t.isStructEnd()) {
                    --depth;
                }
            }
        }
        assertEquals(10, maxDepth);

        // One past, as well as way past: not
        for (int count : new int[] { 10, 100_000 }) {
            doc = first + _repeat(next, count) + "=value";
            try (JsonParser p = PROPS_MAPPER_CONSTR.reader(schema).createParser(doc)) {
                StreamConstraintsException e = assertThrows(StreamConstraintsException.class,
                        () -> p.nextToken());
                assertEquals(READ_DEPTH_EXCEEDED_MSG,
                        e.getMessage());
            }
        }
    }

    // Variants that do not take constraints should use the default ones
    @SuppressWarnings("deprecation")
    @Test
    public void testDefaultMaxDepthWithoutConstraints() throws Exception
    {
        final JavaPropsSchema schema = JavaPropsSchema.emptySchema();
        final int maxDepth = StreamReadConstraints.defaults().getMaxNestingDepth();

        Map<?,?> ok = Collections.singletonMap("a" + _repeat(".a", maxDepth - 1), "value");
        assertNotNull(JPropNodeBuilder.build(ok, schema));

        Properties tooDeep = new Properties();
        tooDeep.put("a" + _repeat(".a", maxDepth), "value");
        for (Executable call : new Executable[] {
                () -> JPropNodeBuilder.build(tooDeep, schema),
                () -> JPropNodeBuilder.build(schema, tooDeep)
        }) {
            UncheckedIOException e = assertThrows(UncheckedIOException.class, call);
            assertInstanceOf(StreamConstraintsException.class, e.getCause());
            assertTrue(e.getCause().getMessage().startsWith(
                    "Document nesting depth (" + (maxDepth + 1) + ") exceeds the maximum allowed"),
                    "unexpected exception message: " + e.getCause().getMessage());
        }
    }

    // Used to fail with `StackOverflowError`
    @Test
    public void testDeepIndexOnlyWithUnconstrainedMapper() throws Exception
    {
        final int count = 100_000;
        int arrays = 0;
        try (JsonParser p = PROPS_MAPPER_UNCONSTR
                .reader(JavaPropsSchema.emptySchema().withoutPathSeparator())
                .createParser("a" + _repeat("[1]", count) + "=value")) {
            JsonToken t;
            while ((t = p.nextToken()) != null) {
                if (t == JsonToken.START_ARRAY) {
                    ++arrays;
                }
            }
        }
        assertEquals(count, arrays);
    }

    private String _repeat(String str, int count) {
        return String.join("", Collections.nCopies(count, str));
    }

    private JsonNode createDeepNestedDoc(final int depth) throws Exception
    {
        final ObjectNode root = PROPS_MAPPER_VANILLA.createObjectNode();
        ObjectNode curr = root;
        for (int i = 0; i < depth; ++i) {
            curr = curr.putObject("nested"+i);
        }
        curr.put("value", 42);
        return root;
    }

    private String createDeepNestedString(final int depth) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < depth; i++) {
            if (i > 1) sb.append('.');
            sb.append('a');
        }
        sb.append("=val");
        return sb.toString();
    }
}
