package com.fasterxml.jackson.dataformat.csv.deser;

import java.io.*;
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

    private final static int DEFAULT_MAX_PLUS = CsvSchema.DEFAULT_MAX_COLUMNS + 1;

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
