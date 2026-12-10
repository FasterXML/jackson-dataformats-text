package com.fasterxml.jackson.dataformat.csv.deser;

import java.io.*;
import java.util.Collections;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.exc.StreamReadException;
import com.fasterxml.jackson.databind.MappingIterator;
import com.fasterxml.jackson.databind.ObjectReader;

import com.fasterxml.jackson.dataformat.csv.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for the per-schema header-column limit configured via
 * {@link CsvSchema#withMaxColumns(int)} (and {@code CsvSchema.Builder#setMaxColumns(int)}),
 * which overrides the default {@link CsvSchema#DEFAULT_MAX_COLUMNS}.
 */
public class CsvSchemaMaxColumnsTest extends ModuleTestBase
{
    // NOTE: failure cases use `MappingIterator.nextValue()`, not `next()`: latter
    // would wrap exceptions as `RuntimeJsonMappingException`

    private final static int LIMIT = 10;

    private final CsvMapper MAPPER = mapperForCsv();

    // Header read into an empty schema: a lowered limit is accepted exactly
    @Test
    public void testLoweredLimitAtBoundary() throws Exception
    {
        ObjectReader r = MAPPER.readerFor(Map.class)
                .with(CsvSchema.emptySchema().withHeader().withMaxColumns(LIMIT));
        try (MappingIterator<Map<String, Object>> it = r.readValues(_header(LIMIT) + "x\n")) {
            Map<String, Object> row = it.next();
            assertEquals("x", row.get("c0"));
            assertFalse(it.hasNext());
        }
    }

    // Header read into an empty schema: one column over the lowered limit fails
    @Test
    public void testLoweredLimitOverBoundary() throws Exception
    {
        ObjectReader r = MAPPER.readerFor(Map.class)
                .with(CsvSchema.emptySchema().withHeader().withMaxColumns(LIMIT));
        try (MappingIterator<Map<String, Object>> it = r.readValues(_header(LIMIT + 1) + "x\n")) {
            it.nextValue();
            fail("Should not pass with " + (LIMIT + 1) + " header columns");
        } catch (StreamReadException e) {
            verifyException(e, "Too many header columns: maximum of " + LIMIT + " allowed");
        }
    }

    // The point of the setting: it bounds the per-row null expansion done by
    // INSERT_NULLS_FOR_MISSING_COLUMNS, by rejecting the oversized header up front
    @Test
    public void testLoweredLimitRejectsInsertNullsExpansion() throws Exception
    {
        CsvMapper mapper = CsvMapper.builder()
                .enable(CsvParser.Feature.INSERT_NULLS_FOR_MISSING_COLUMNS)
                .build();
        ObjectReader r = mapper.readerFor(Map.class)
                .with(CsvSchema.emptySchema().withHeader().withMaxColumns(LIMIT));
        try (MappingIterator<Map<String, Object>> it = r.readValues(_header(LIMIT + 1) + "x\n")) {
            it.nextValue();
            fail("Should not pass with " + (LIMIT + 1) + " header columns");
        } catch (StreamReadException e) {
            verifyException(e, "Too many header columns: maximum of " + LIMIT + " allowed");
        }
    }

    // Skip path (schema has columns, no reordering, non-strict headers) honors the lowered limit
    @Test
    public void testLoweredLimitOnSkippedHeader() throws Exception
    {
        CsvSchema schema = CsvSchema.builder()
                .addColumn("c0")
                .build()
                .withHeader()
                .withMaxColumns(LIMIT);
        ObjectReader r = MAPPER.readerFor(Map.class).with(schema);
        try (MappingIterator<Map<String, Object>> it = r.readValues(_header(LIMIT + 1) + "x\n")) {
            it.nextValue();
            fail("Should not pass with " + (LIMIT + 1) + " header columns");
        } catch (StreamReadException e) {
            verifyException(e, "Too many header columns: maximum of " + LIMIT + " allowed");
        }
    }

    // Skip path: lowered limit is accepted exactly
    @Test
    public void testLoweredLimitOnSkippedHeaderAtBoundary() throws Exception
    {
        CsvSchema schema = CsvSchema.builder()
                .addColumn("c0")
                .build()
                .withHeader()
                .withMaxColumns(LIMIT);
        ObjectReader r = MAPPER.readerFor(Map.class).with(schema);
        try (MappingIterator<Map<String, Object>> it = r.readValues(_header(LIMIT) + "x\n")) {
            Map<String, Object> row = it.next();
            assertEquals("x", row.get("c0"));
            assertFalse(it.hasNext());
        }
    }

    // Reordering path (schema has columns, column reordering enabled) honors the lowered limit
    @Test
    public void testLoweredLimitOnReorderedHeader() throws Exception
    {
        CsvSchema schema = CsvSchema.builder()
                .addColumn("c0")
                .build()
                .withHeader()
                .withColumnReordering(true)
                .withMaxColumns(LIMIT);
        ObjectReader r = MAPPER.readerFor(Map.class).with(schema);
        try (MappingIterator<Map<String, Object>> it = r.readValues(_header(LIMIT + 1) + "x\n")) {
            it.nextValue();
            fail("Should not pass with " + (LIMIT + 1) + " header columns");
        } catch (StreamReadException e) {
            verifyException(e, "Too many header columns: maximum of " + LIMIT + " allowed");
        }
    }

    // withMaxColumns value is configurable both ways and survives other withXxx() calls
    @Test
    public void testSettingIsCarriedThroughSchema() throws Exception
    {
        assertEquals(CsvSchema.DEFAULT_MAX_COLUMNS,
                CsvSchema.emptySchema().getMaxColumns());

        // order of withXxx() should not matter
        assertEquals(LIMIT,
                CsvSchema.emptySchema().withMaxColumns(LIMIT).withHeader().getMaxColumns());
        assertEquals(LIMIT,
                CsvSchema.emptySchema().withHeader().withMaxColumns(LIMIT).getMaxColumns());

        // Builder.setMaxColumns() and rebuild() carry it too
        CsvSchema built = CsvSchema.builder().setMaxColumns(LIMIT).build();
        assertEquals(LIMIT, built.getMaxColumns());
        assertEquals(LIMIT, built.rebuild().build().getMaxColumns());

        // raising above the default is allowed
        assertEquals(DEFAULT_MAX_PLUS, CsvSchema.emptySchema().withMaxColumns(DEFAULT_MAX_PLUS).getMaxColumns());
    }

    @Test
    public void testIllegalMaxColumnsRejected() throws Exception
    {
        try {
            CsvSchema.emptySchema().withMaxColumns(0);
            fail("Should not accept maxColumns of 0");
        } catch (IllegalArgumentException e) {
            verifyException(e, "must be at least 1");
        }
        try {
            CsvSchema.builder().setMaxColumns(-3);
            fail("Should not accept negative maxColumns");
        } catch (IllegalArgumentException e) {
            verifyException(e, "must be at least 1");
        }
    }

    // CsvSchema is Serializable; the new field must survive a round-trip
    @Test
    public void testMaxColumnsSurvivesJavaSerialization() throws Exception
    {
        CsvSchema schema = CsvSchema.emptySchema().withHeader().withMaxColumns(LIMIT);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(schema);
        }
        CsvSchema back;
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            back = (CsvSchema) in.readObject();
        }
        assertEquals(LIMIT, back.getMaxColumns());
    }

    // With ALLOW_TRAILING_COMMA (enabled by default), the empty name after a
    // trailing comma is not a column, so it must not count against the limit
    @Test
    public void testTrailingCommaAtLimit() throws Exception
    {
        ObjectReader r = MAPPER.readerFor(Map.class)
                .with(CsvSchema.emptySchema().withHeader().withMaxColumns(LIMIT));
        try (MappingIterator<Map<String, Object>> it = r.readValues(_headerWithTrailingComma(LIMIT) + "x\n")) {
            Map<String, Object> row = it.nextValue();
            assertEquals("x", row.get("c0"));
            assertFalse(row.containsKey(""));
            assertFalse(it.hasNextValue());
        }
    }

    @Test
    public void testTrailingCommaOverLimit() throws Exception
    {
        ObjectReader r = MAPPER.readerFor(Map.class)
                .with(CsvSchema.emptySchema().withHeader().withMaxColumns(LIMIT));
        _verifyTooManyColumns(r, _headerWithTrailingComma(LIMIT + 1));
    }

    // The one extra name allowed for a trailing comma must actually be empty
    @Test
    public void testTrailingCommaAllowanceNotForNonEmptyName() throws Exception
    {
        ObjectReader r = MAPPER.readerFor(Map.class)
                .with(CsvSchema.emptySchema().withHeader().withMaxColumns(LIMIT));
        _verifyTooManyColumns(r, _header(LIMIT + 1));
    }

    // Without ALLOW_TRAILING_COMMA the trailing empty name is a column, and counts
    @Test
    public void testTrailingCommaCountsWhenFeatureDisabled() throws Exception
    {
        ObjectReader r = MAPPER.readerFor(Map.class)
                .with(CsvSchema.emptySchema().withHeader().withMaxColumns(LIMIT))
                .without(CsvParser.Feature.ALLOW_TRAILING_COMMA);
        _verifyTooManyColumns(r, _headerWithTrailingComma(LIMIT));
    }

    // Same for the skip path (schema has columns, no reordering)
    @Test
    public void testTrailingCommaAtLimitOnSkippedHeader() throws Exception
    {
        ObjectReader r = MAPPER.readerFor(Map.class).with(_skipSchema());
        try (MappingIterator<Map<String, Object>> it = r.readValues(_headerWithTrailingComma(LIMIT) + "x\n")) {
            Map<String, Object> row = it.nextValue();
            assertEquals("x", row.get("c0"));
            assertFalse(it.hasNextValue());
        }
    }

    @Test
    public void testTrailingCommaOverLimitOnSkippedHeader() throws Exception
    {
        ObjectReader r = MAPPER.readerFor(Map.class).with(_skipSchema());
        _verifyTooManyColumns(r, _headerWithTrailingComma(LIMIT + 1));
        _verifyTooManyColumns(r, _header(LIMIT + 1));
    }

    // Allowance for the trailing empty name must not overflow at the maximum limit
    @Test
    public void testTrailingCommaWithMaxIntLimit() throws Exception
    {
        ObjectReader r = MAPPER.readerFor(Map.class)
                .with(CsvSchema.emptySchema().withHeader().withMaxColumns(Integer.MAX_VALUE));
        try (MappingIterator<Map<String, Object>> it = r.readValues(_headerWithTrailingComma(3) + "x\n")) {
            assertEquals("x", it.nextValue().get("c0"));
        }
        r = MAPPER.readerFor(Map.class).with(CsvSchema.builder().addColumn("c0").build()
                .withHeader().withMaxColumns(Integer.MAX_VALUE));
        try (MappingIterator<Map<String, Object>> it = r.readValues(_headerWithTrailingComma(3) + "x\n")) {
            assertEquals("x", it.nextValue().get("c0"));
        }
    }

    // Limit does not restrict columns the schema itself defines: a header matching
    // the schema is accepted, even if schema has more columns than the limit
    @Test
    public void testSchemaColumnsAboveLimitOnSkippedHeader() throws Exception
    {
        final int count = LIMIT * 2;
        ObjectReader r = MAPPER.readerFor(Map.class)
                .with(_schemaWithColumns(count).withHeader().withMaxColumns(LIMIT));
        try (MappingIterator<Map<String, Object>> it = r.readValues(_header(count) + "x\n")) {
            assertEquals("x", it.nextValue().get("c0"));
            assertFalse(it.hasNextValue());
        }
        // but still bounded: one more than schema defines fails
        _verifyTooManyColumns(r, _header(count + 1), count);
    }

    @Test
    public void testSchemaColumnsAboveLimitOnReorderedHeader() throws Exception
    {
        final int count = LIMIT * 2;
        ObjectReader r = MAPPER.readerFor(Map.class)
                .with(_schemaWithColumns(count).withHeader().withColumnReordering(true)
                        .withMaxColumns(LIMIT));
        try (MappingIterator<Map<String, Object>> it = r.readValues(_header(count) + "x\n")) {
            assertEquals("x", it.nextValue().get("c0"));
            assertFalse(it.hasNextValue());
        }
        _verifyTooManyColumns(r, _header(count + 1), count);
    }

    // Builder field set to non-positive value (bypassing `setMaxColumns()`)
    // means "default", not failure
    @Test
    public void testBuilderWithNonPositiveMaxColumnsField() throws Exception
    {
        CsvSchema.Builder b = new CsvSchema.Builder() {
            {
                _maxColumns = 0;
            }
        };
        assertEquals(CsvSchema.DEFAULT_MAX_COLUMNS, b.build().getMaxColumns());
    }

    // A schema deserialized from a pre-2.24 version has `_maxColumns` of 0 (field
    // did not exist); it must behave as the default, including through rebuild(),
    // which is what CsvParser does when building a schema from the header line
    @Test
    public void testPre224SchemaWithZeroMaxColumns() throws Exception
    {
        // withHeader() carries the 0 over, as for any withXxx() on such a schema
        CsvSchema legacy = new LegacySchema().withHeader();
        assertEquals(CsvSchema.DEFAULT_MAX_COLUMNS, legacy.getMaxColumns());
        assertEquals(CsvSchema.DEFAULT_MAX_COLUMNS, legacy.rebuild().build().getMaxColumns());

        ObjectReader r = MAPPER.readerFor(Map.class).with(legacy);
        try (MappingIterator<Map<String, Object>> it = r.readValues(_header(LIMIT + 1) + "x\n")) {
            Map<String, Object> row = it.nextValue();
            assertEquals("x", row.get("c0"));
            assertFalse(it.hasNextValue());
        }
    }

    @Test
    public void testToStringIncludesMaxColumns() throws Exception
    {
        assertTrue(CsvSchema.emptySchema().toString()
                .contains("maxColumns=" + CsvSchema.DEFAULT_MAX_COLUMNS));
        assertTrue(CsvSchema.emptySchema().withMaxColumns(LIMIT).toString()
                .contains("maxColumns=" + LIMIT));
    }

    // Emulates the state of a CsvSchema deserialized from pre-2.24 bytes
    @SuppressWarnings("serial")
    static class LegacySchema extends CsvSchema {
        LegacySchema() {
            super(new Column[0], 0,
                    DEFAULT_COLUMN_SEPARATOR, DEFAULT_QUOTE_CHAR, DEFAULT_ESCAPE_CHAR,
                    DEFAULT_LINEFEED, DEFAULT_ARRAY_ELEMENT_SEPARATOR,
                    DEFAULT_NULL_VALUE, Collections.<String, Column>emptyMap(),
                    DEFAULT_ANY_PROPERTY_NAME,
                    0);
        }
    }

    private final static int DEFAULT_MAX_PLUS = CsvSchema.DEFAULT_MAX_COLUMNS + 1;

    private static CsvSchema _skipSchema() {
        return CsvSchema.builder()
                .addColumn("c0")
                .build()
                .withHeader()
                .withMaxColumns(LIMIT);
    }

    private void _verifyTooManyColumns(ObjectReader r, String header) throws Exception {
        _verifyTooManyColumns(r, header, LIMIT);
    }

    private void _verifyTooManyColumns(ObjectReader r, String header, int limit) throws Exception {
        try (MappingIterator<Map<String, Object>> it = r.readValues(header + "x\n")) {
            it.nextValue();
            fail("Should not pass with header: " + header.trim());
        } catch (StreamReadException e) {
            verifyException(e, "Too many header columns: maximum of " + limit + " allowed");
        }
    }

    private static CsvSchema _schemaWithColumns(int columns) {
        CsvSchema.Builder b = CsvSchema.builder();
        for (int i = 0; i < columns; ++i) {
            b.addColumn("c" + i);
        }
        return b.build();
    }

    private static String _headerWithTrailingComma(int columns) {
        String h = _header(columns);
        return h.substring(0, h.length() - 1) + ",\n";
    }

    private static String _header(int columns) {
        StringBuilder sb = new StringBuilder(columns * 7);
        for (int i = 0; i < columns; ++i) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('c').append(i);
        }
        return sb.append('\n').toString();
    }
}
