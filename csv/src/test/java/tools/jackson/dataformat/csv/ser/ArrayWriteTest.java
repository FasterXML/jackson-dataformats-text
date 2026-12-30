package tools.jackson.dataformat.csv.ser;

import java.io.StringWriter;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import tools.jackson.core.JsonGenerator;

import tools.jackson.dataformat.csv.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

// Tests for verifying that it is possible to write "simple" arrays
// (ones with scalar serializations) as CSV
public class ArrayWriteTest extends ModuleTestBase
{
    @JsonPropertyOrder({"id", "values", "extra"})
    static class ValueEntry {
        public String id, extra;
        public int[] values;

        public ValueEntry(String id, String extra, int... v) {
            this.id = id;
            this.extra = extra;
            values = v;
        }
    }

    @JsonPropertyOrder({"a", "b", "c"})
    static class Pojo90 {

        public String[] a = new String[]{"", "foo"};

        public String[] b = new String[]{null, "bar"};

        public String[] c = new String[]{"baz",null};
    }

    /*
    /**********************************************************************
    /* Test methods
    /**********************************************************************
     */

    private final CsvMapper MAPPER = CsvMapper.shared();
    
    @Test
    public void testSimpleExplicit() throws Exception
    {
        ValueEntry input = new ValueEntry("foo", "stuff", 1, 2, 3);
        String csv = MAPPER.writerWithSchemaFor(ValueEntry.class)
                .writeValueAsString(input)
                .trim();
        assertEquals("foo,1;2;3,stuff", csv);
    }

    @JsonPropertyOrder({"id", "longs", "doubles", "floats", "shorts"})
    static class NumberArrays {
        public String id = "n";
        public long[] longs = new long[] { 0L, -1L, 1L << 40 };
        public double[] doubles = new double[] { -0.0, 1.25, 1e-7, Double.NaN };
        public float[] floats = new float[] { 1.89f, 1.4e-45f, Float.POSITIVE_INFINITY };
        public short[] shorts = new short[] { -1, 300 };
    }

    // Numeric array elements are appended directly (no intermediate String),
    // output must match `String.valueOf()`. NOTE: kept short enough not to
    // trigger quoting of long values
    @Test
    public void testNumberArrays() throws Exception
    {
        NumberArrays input = new NumberArrays();
        String csv = MAPPER.writerWithSchemaFor(NumberArrays.class)
                .writeValueAsString(input)
                .trim();
        assertEquals("n,0;-1;1099511627776"
                + ",-0.0;1.25;1.0E-7;NaN"
                + ",1.89;1.4E-45;Infinity"
                + ",-1;300", csv);
    }

    @Test
    public void testCharArrayElements() throws Exception
    {
        CsvSchema schema = CsvSchema.builder()
                .addColumn("id")
                .addArrayColumn("values", ";")
                .build();
        StringWriter sw = new StringWriter();
        try (JsonGenerator g = MAPPER.writer(schema).createGenerator(sw)) {
            g.writeStartObject();
            g.writeName("id");
            g.writeString("foo");
            g.writeName("values");
            g.writeStartArray();
            g.writeString("xxabcyy".toCharArray(), 2, 3);
            g.writeString("def");
            g.writeString("ghi".toCharArray(), 0, 3);
            g.writeEndArray();
            g.writeEndObject();
        }
        assertEquals("foo,abc;def;ghi\n", sw.toString());
    }

    @Test
    public void testSeparatorOverride() throws Exception
    {
        ValueEntry input = new ValueEntry("foo", "stuff", 1, 2, 3);
        String csv = MAPPER.writer(CsvSchema.builder()
                .addColumn("id")
                .addArrayColumn("values", " ")
                .addColumn("extra")
                .build())
                .writeValueAsString(input)
                .trim();
        // gets quoted due to white space
        assertEquals("foo,\"1 2 3\",stuff", csv);
    }

    @JsonPropertyOrder({"id", "values"})
    static class StringArrayEntry {
        public String id;
        public String[] values;

        public StringArrayEntry(String id, String... v) {
            this.id = id;
            values = v;
        }
    }

    // Array elements are joined with the array element separator and split back on
    // it when read, so an element that contains the separator must not be written
    // out as if it were two elements
    @Test
    public void testArrayElementWithSeparator() throws Exception
    {
        StringArrayEntry input = new StringArrayEntry("foo", "user;admin", "guest");
        try {
            String csv = MAPPER.writerWithSchemaFor(StringArrayEntry.class)
                    .writeValueAsString(input);
            fail("Should not pass, got: "+csv);
        } catch (CsvWriteException e) {
            verifyException(e, "contains the array element separator");
            verifyException(e, "user;admin");
        }
    }

    @Test
    public void testArrayElementWithMultiCharSeparator() throws Exception
    {
        CsvSchema schema = CsvSchema.builder()
                .addColumn("id")
                .addArrayColumn("values", "||")
                .build();
        StringArrayEntry input = new StringArrayEntry("foo", "a||b");
        try {
            String csv = MAPPER.writer(schema).writeValueAsString(input);
            fail("Should not pass, got: "+csv);
        } catch (CsvWriteException e) {
            verifyException(e, "contains the array element separator");
        }
        // but a single pipe is fine
        assertEquals("foo,a|b",
                MAPPER.writer(schema)
                    .writeValueAsString(new StringArrayEntry("foo", "a|b"))
                    .trim());
    }

    @Test
    public void testCharArrayElementWithSeparator() throws Exception
    {
        CsvSchema schema = CsvSchema.builder()
                .addColumn("id")
                .addArrayColumn("values", ";")
                .build();
        StringWriter sw = new StringWriter();
        JsonGenerator g = MAPPER.writer(schema).createGenerator(sw);
        g.writeStartObject();
        g.writeName("id");
        g.writeString("foo");
        g.writeName("values");
        g.writeStartArray();
        try {
            g.writeString("xxa;byy".toCharArray(), 2, 3);
            fail("Should not pass");
        } catch (CsvWriteException e) {
            verifyException(e, "contains the array element separator");
            verifyException(e, "a;b");
        }
    }

    @JsonPropertyOrder({"id", "values"})
    static class DoubleArrayEntry {
        public String id;
        public double[] values;

        public DoubleArrayEntry(String id, double... v) {
            this.id = id;
            values = v;
        }
    }

    // The separator may also be formed by the end of one element and the separator
    // appended after it, so an element is checked once it is complete as well
    @Test
    public void testArrayElementSeparatorAcrossBoundary() throws Exception
    {
        CsvSchema schema = CsvSchema.builder()
                .addColumn("id")
                .addArrayColumn("values", "||")
                .build();
        try {
            String csv = MAPPER.writer(schema)
                    .writeValueAsString(new StringArrayEntry("foo", "a|", "b"));
            fail("Should not pass, got: "+csv);
        } catch (CsvWriteException e) {
            verifyException(e, "Array element #0 contains the array element separator");
            verifyException(e, "a|");
        }
        // but a trailing separator character in the last element still reads back as written
        assertEquals("foo,b||a|",
                MAPPER.writer(schema)
                    .writeValueAsString(new StringArrayEntry("foo", "b", "a|"))
                    .trim());
    }

    // Number elements are appended without an up-front check, so they are verified
    // once the element is complete
    @Test
    public void testNumberArrayElementWithSeparator() throws Exception
    {
        CsvSchema dot = CsvSchema.builder()
                .addColumn("id")
                .addArrayColumn("values", ".")
                .build();
        try {
            String csv = MAPPER.writer(dot)
                    .writeValueAsString(new DoubleArrayEntry("foo", 1.5, 2.5));
            fail("Should not pass, got: "+csv);
        } catch (CsvWriteException e) {
            verifyException(e, "Array element #0 contains the array element separator");
        }

        CsvSchema minus = CsvSchema.builder()
                .addColumn("id")
                .addArrayColumn("values", "-")
                .build();
        try {
            String csv = MAPPER.writer(minus)
                    .writeValueAsString(new DoubleArrayEntry("foo", 1.5, -2.5));
            fail("Should not pass, got: "+csv);
        } catch (CsvWriteException e) {
            verifyException(e, "Array element #1 contains the array element separator");
        }
    }

    @Test
    public void testArraysWithNulls() throws Exception
    {
        Pojo90 value = new Pojo90();
        String csvContent = MAPPER.writer(MAPPER.schemaFor(Pojo90.class)
                .withHeader())
                .writeValueAsString(value);
        String[] lines = csvContent.split("\\n");
        assertEquals(2, lines.length);
        assertEquals("a,b,c", lines[0]);
        assertEquals(";foo,;bar,baz;", lines[1]);
    }
}
