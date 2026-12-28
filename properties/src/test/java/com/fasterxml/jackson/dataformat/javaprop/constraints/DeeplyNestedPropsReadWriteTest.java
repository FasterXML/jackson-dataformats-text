package com.fasterxml.jackson.dataformat.javaprop.constraints;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.core.exc.StreamConstraintsException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.javaprop.*;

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
            assertEquals("Document nesting depth (11) exceeds the maximum allowed (10, from `StreamReadConstraints.getMaxNestingDepth()`)",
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
        final JavaPropsFactory factory = JavaPropsFactory.builder()
                .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(Integer.MAX_VALUE).build())
                .build();
        final ObjectMapper mapper = propertiesMapperBuilder(factory).build();
        try (JsonParser p = mapper.createParser(doc)) {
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
                assertEquals("Document nesting depth (11) exceeds the maximum allowed (10, from `StreamReadConstraints.getMaxNestingDepth()`)",
                        e.getMessage());
            }
        }
    }

    // Used to fail with `StackOverflowError`
    @Test
    public void testDeepIndexOnlyWithUnconstrainedMapper() throws Exception
    {
        final int count = 100_000;
        final JavaPropsFactory factory = JavaPropsFactory.builder()
                .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(Integer.MAX_VALUE).build())
                .build();
        final ObjectMapper mapper = propertiesMapperBuilder(factory).build();
        int arrays = 0;
        try (JsonParser p = mapper.reader(JavaPropsSchema.emptySchema().withoutPathSeparator())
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
        StringBuilder sb = new StringBuilder(str.length() * count);
        while (--count >= 0) {
            sb.append(str);
        }
        return sb.toString();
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
