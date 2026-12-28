package tools.jackson.dataformat.csv.schema;

import java.util.*;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import tools.jackson.dataformat.csv.*;
import tools.jackson.dataformat.csv.CsvSchema.Column;

import static org.junit.jupiter.api.Assertions.*;


public class CsvSchemaTest extends ModuleTestBase
{
    @JsonPropertyOrder({ "a", "b", "c", "d" })
    static class Mixed {
        public int a, b, c, d;
    }

    @JsonPropertyOrder({ "a", "b", "c" })
    static class ArrayWrapper {
        public int[] a;
        public int b;
        public List<String> c;
    }

    // for [dataformat-csv#74]
    static class Point {
        public int y;
        public int x;
    }

    @JsonPropertyOrder()
    public static class PointWithAnnotation extends Point {}

    // for [dataformats-text#142]
    interface Named {
        public String getFirstName();
        public String getLastName();
    }

    static abstract class YZ {
        public abstract int getY();
        public abstract int getZ();
    }

    // for [dataformats-text#115]
    static class PointWithExplicitIndices115 {
        public int z;

        @JsonProperty(required = true, value = "y", index = 1)
        public int y;

        @JsonProperty(required = true, value = "x", index = 2)
        public int x;
    }

    /*
    /**********************************************************************
    /* Test methods
    /**********************************************************************
     */

    final CsvMapper MAPPER = mapperForCsv();
    
    @Test
    public void testUserWithTypedAutoSchema() throws Exception
    {
        CsvSchema schema = MAPPER.typedSchemaFor(FiveMinuteUser.class);
        assertEquals("[\"firstName\",\"lastName\",\"gender\",\"verified\",\"userImage\"]",
                schema.getColumnDesc());
        assertEquals(5, schema.size());
        Iterator<Column> it = schema.iterator();
        CsvSchema.Column col;

        col = it.next();
        assertEquals("firstName", col.getName());
        assertEquals(CsvSchema.ColumnType.STRING, col.getType());
        
        col = it.next();
        assertEquals("lastName", col.getName());
        assertEquals(CsvSchema.ColumnType.STRING, col.getType());

        col = it.next();
        assertEquals("gender", col.getName());
        assertEquals(CsvSchema.ColumnType.NUMBER_OR_STRING, col.getType());

        col = it.next();
        assertEquals("verified", col.getName());
        assertEquals(CsvSchema.ColumnType.BOOLEAN, col.getType());

        col = it.next();
        assertEquals("userImage", col.getName());
        assertEquals(CsvSchema.ColumnType.STRING, col.getType());
        assertFalse(it.hasNext());

        // Then verify linkage
        _verifyLinks(schema);

        // and then modify it a bit
        CsvSchema.Builder b = schema.rebuild();
        b.removeColumn(1); // lastName;
        assertEquals(4, b.build().size());
    }

    @Test
    public void testArrayWithTypedAutoSchema() throws Exception
    {
        CsvSchema schema = MAPPER.typedSchemaFor(ArrayWrapper.class);
        assertEquals("[\"a\",\"b\",\"c\"]",
                schema.getColumnDesc());
        assertEquals(3, schema.size());
        Iterator<Column> it = schema.iterator();
        CsvSchema.Column col;

        col = it.next();
        assertEquals("a", col.getName());
        assertEquals(CsvSchema.ColumnType.ARRAY, col.getType());
        col = it.next();
        assertEquals("b", col.getName());
        assertEquals(CsvSchema.ColumnType.NUMBER, col.getType());
        col = it.next();
        assertEquals("c", col.getName());
        // List:
        assertEquals(CsvSchema.ColumnType.ARRAY, col.getType());
        assertFalse(it.hasNext());

        _verifyLinks(schema);
    }
    
    // for [dataformat-csv#42]
    @Test
    public void testReorderByName() throws Exception
    {
        CsvMapper mapper = mapperForCsv();
        CsvSchema schema = mapper.schemaFor(Mixed.class);
        assertEquals(a2q("['a','b','c','d']"), schema.getColumnDesc());
        schema = schema.sortedBy("b", "c");
        assertEquals(a2q("['b','c','a','d']"), schema.getColumnDesc());

        _verifyLinks(schema);
    }

    // for [dataformat-csv#42]
    @Test
    public void testReorderWithComparator() throws Exception
    {
        CsvSchema schema = MAPPER.schemaFor(Mixed.class);
        schema = schema.sortedBy(Collections.<String>reverseOrder());
        assertEquals(a2q("['d','c','b','a']"), schema.getColumnDesc());

        _verifyLinks(schema);
    }

    @Test
    public void testColumnDescForEmptyScheme() throws Exception
    {
        CsvSchema schema = CsvSchema.emptySchema();
        assertEquals("[]", schema.getColumnDesc());
    }

    private void _verifyLinks(CsvSchema schema)
    {
        List<Column> all = new ArrayList<Column>();
        for (Column col : schema) {
            all.add(col);
        }

        Column prev = null;
        for (int i = all.size(); --i >= 0; ) {
            Column curr = all.get(i);
            assertSame(prev, curr.getNext());
            prev = curr;
        }
    }

    // For [dataformat-csv#74]: problems applying default do-sort handling
    @Test
    public void testSchemaWithOrdering() throws Exception
    {
        CsvSchema schema1 = MAPPER.schemaFor(Point.class);
        CsvSchema schema2 = MAPPER.schemaFor(PointWithAnnotation.class);

        assertEquals(schema1.size(), schema2.size());
        assertEquals(schema1.column(0).getName(), schema2.column(0).getName());
    }

    // For pull request 89
    @Test
    public void testSchemaWithReordering()
    {
        // Checks flags are handled properly through builder, getters
        // and with* functions
        CsvSchema schemaWithReordering = CsvSchema.builder()
                .setUseHeader(true)
                .setReorderColumns(true)
                .build();

        assertTrue(schemaWithReordering.reordersColumns());
        CsvSchema schemaWithoutReordering = schemaWithReordering.withColumnReordering(false);
        assertFalse(schemaWithoutReordering.reordersColumns());
    }

    // For [dataformat-csv#142]: append columns from POJOs
    @Test
    public void testSchemaComposition() throws Exception
    {
        CsvSchema pointSchema = MAPPER.typedSchemaFor(Point.class);
        CsvSchema yzSchema = MAPPER.typedSchemaFor(YZ.class);
        CsvSchema namedSchema = MAPPER.typedSchemaFor(Named.class);
        
        // should only add `z` since there's already `y`
        CsvSchema schema = pointSchema;
        schema = schema.withColumnsFrom(yzSchema);
        // but then two name properties
        schema = schema.withColumnsFrom(namedSchema);

        assertEquals(5, schema.size());
        Iterator<CsvSchema.Column> it = schema.iterator();
        assertEquals("x", it.next().getName());
        assertEquals("y", it.next().getName());
        assertEquals("z", it.next().getName());
        assertEquals("firstName", it.next().getName());
        assertEquals("lastName", it.next().getName());

        // and try alternate way as well.
        CsvSchema.Builder builder = CsvSchema.builder();
        builder.addColumnsFrom(yzSchema)
            .addColumnsFrom(namedSchema)
            .addColumnsFrom(pointSchema);
        schema = builder.build();

        assertEquals(5, schema.size());
        it = schema.iterator();
        assertEquals("y", it.next().getName());
        assertEquals("z", it.next().getName());
        assertEquals("firstName", it.next().getName());
        assertEquals("lastName", it.next().getName());
        assertEquals("x", it.next().getName());
    }

    // For [dataformat-csv#115]: honor JsonProperty index
    @Test
    public void testSchemaWithExplicitIndices()
    {
        CsvSchema pointSchema = MAPPER.typedSchemaFor(PointWithExplicitIndices115.class);

        assertEquals("y", pointSchema.column(0).getName());
        assertEquals("x", pointSchema.column(1).getName());
        assertEquals("z", pointSchema.column(2).getName());

        _verifyLinks(pointSchema);
    }

    // For [dataformats-text#699]: modify columns in Builder by name
    @Test
    public void testModifyColumnsByName()
    {
        CsvSchema.Builder b = CsvSchema.builder()
                .addColumn("a", CsvSchema.ColumnType.STRING)
                .addColumn("b", CsvSchema.ColumnType.NUMBER)
                .addColumn("c", CsvSchema.ColumnType.BOOLEAN);

        // rename by name maps to same slot as rename by index
        b.renameColumn("b", "b2");
        // replace by name preserves position, changes type; note that index of
        // the replacement Column is deliberately "wrong" (0, not 2) to verify it
        // is ignored -- the whole point being caller need not know the index
        b.replaceColumn("c", new Column(0, "c2", CsvSchema.ColumnType.STRING));

        CsvSchema schema = b.build();
        assertEquals(3, schema.size());
        assertEquals("a", schema.column(0).getName());
        assertEquals("b2", schema.column(1).getName());
        assertEquals(CsvSchema.ColumnType.NUMBER, schema.column(1).getType());
        assertEquals("c2", schema.column(2).getName());
        assertEquals(CsvSchema.ColumnType.STRING, schema.column(2).getType());
        // ... and index gets renumbered to match actual position
        assertEquals(2, schema.column(2).getIndex());
        assertEquals(2, schema.columnIndex("c2"));

        // remove by name drops just that column
        CsvSchema shrunk = schema.rebuild().removeColumn("a").build();
        assertEquals(2, shrunk.size());
        assertEquals("b2", shrunk.column(0).getName());
        assertEquals("c2", shrunk.column(1).getName());
    }

    // For [dataformats-text#699]: type and array-element-separator by name too
    @Test
    public void testModifyColumnSettingsByName()
    {
        CsvSchema.Builder b = CsvSchema.builder()
                .addColumn("a", CsvSchema.ColumnType.STRING)
                .addColumn("tags", CsvSchema.ColumnType.ARRAY);

        b.setColumnType("a", CsvSchema.ColumnType.NUMBER);
        b.setArrayElementSeparator("tags", ";");

        CsvSchema schema = b.build();
        assertEquals(CsvSchema.ColumnType.NUMBER, schema.column(0).getType());
        assertEquals(";", schema.column(1).getArrayElementSeparator());

        // and removal of separator, likewise by name
        assertEquals("", schema.rebuild().removeArrayElementSeparator("tags")
                .build().column(1).getArrayElementSeparator());
    }

    // For [dataformats-text#699]: non-throwing index lookup from Builder
    @Test
    public void testColumnIndexLookupFromBuilder()
    {
        CsvSchema.Builder b = CsvSchema.builder().addColumn("a").addColumn("b");
        assertEquals(0, b.columnIndex("a"));
        assertEquals(1, b.columnIndex("b"));
        assertEquals(-1, b.columnIndex("missing"));
        // and `hasColumn()` remains consistent with it
        assertTrue(b.hasColumn("a"));
        assertFalse(b.hasColumn("missing"));
    }

    // For [dataformats-text#699]: unknown name should fail fast, and the failure
    // should name the columns that DO exist (as `CsvSchema.withColumn(String,...)` does)
    @Test
    public void testModifyUnknownColumnByName()
    {
        CsvSchema.Builder b = CsvSchema.builder().addColumn("a");
        try {
            b.removeColumn("missing");
            fail("Should not pass");
        } catch (IllegalArgumentException e) {
            verifyException(e, "No column 'missing' in CsvSchema.Builder");
            verifyException(e, "known columns: [a]");
        }
    }
    @Test
    public void testWithoutColumnsClearsLookup()
    {
        CsvSchema original = CsvSchema.builder().addArrayColumn("tags").build()
                .withHeader().withColumnSeparator('|').withNullValue("NULL");
        CsvSchema cleared = original.withoutColumns();

        assertEquals(0, cleared.size());
        assertEquals(-1, cleared.columnIndex("tags"));
        assertNull(cleared.column("tags"));
        assertNull(cleared.columnIgnoreCase("TAGS"));
        assertTrue(cleared.usesHeader());
        assertEquals('|', cleared.getColumnSeparator());
        assertArrayEquals(original.getNullValue(), cleared.getNullValue());
        assertEquals(CsvSchema.ColumnType.ARRAY, original.column("tags").getType());
    }

    @Test
    public void testWithoutColumnsAllowsReusingNames()
    {
        CsvSchema original = CsvSchema.builder().addArrayColumn("tags").build();
        CsvSchema cleared = original.withoutColumns();

        assertEquals(0, cleared.sortedBy("tags").size());
        CsvSchema appended = cleared.withColumnsFrom(CsvSchema.builder()
                .addColumn("tags").build());
        assertEquals(1, appended.size());
        assertEquals(CsvSchema.ColumnType.STRING, appended.column("tags").getType());
    }
}
