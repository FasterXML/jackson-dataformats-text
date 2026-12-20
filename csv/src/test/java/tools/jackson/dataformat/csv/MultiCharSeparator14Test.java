package tools.jackson.dataformat.csv;

import java.io.*;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.core.TokenStreamLocation;
import tools.jackson.core.exc.StreamConstraintsException;
import tools.jackson.core.exc.StreamReadException;

import static org.junit.jupiter.api.Assertions.*;

// [dataformats-text#14]: Support multi-character column separators
public class MultiCharSeparator14Test extends ModuleTestBase
{
    @JsonPropertyOrder({ "a", "b", "c" })
    protected static class Abc {
        public String a, b, c;

        protected Abc() { }
        public Abc(String a, String b, String c) {
            this.a = a;
            this.b = b;
            this.c = c;
        }
    }

    // Reader that returns at most given number of characters per call
    static class ChunkedReader extends FilterReader {
        private final int _chunkSize;

        ChunkedReader(String content, int chunkSize) {
            super(new StringReader(content));
            _chunkSize = chunkSize;
        }

        @Override
        public int read(char[] buf, int offset, int len) throws IOException {
            return super.read(buf, offset, Math.min(len, _chunkSize));
        }
    }

    // Default sizes of buffers used for reading, writing (see `BufferRecycler`)
    private final static int INPUT_BUFFER_LEN = 4000;
    private final static int OUTPUT_BUFFER_LEN = 4000;

    private final static String[] SEPARATORS = {
            "[|]", "||", "|||", "::=", "aab", " | ", "\t\t", "  ", ", ", "\u20AC\u20AC"
    };

    private final CsvMapper MAPPER = mapperForCsv();

    /*
    /**********************************************************************
    /* Test methods, schema
    /**********************************************************************
     */

    @SuppressWarnings("deprecation")
    @Test
    public void testSchemaAccessors() throws Exception
    {
        CsvSchema schema = CsvSchema.emptySchema();
        assertEquals(",", schema.getColumnSeparatorString());
        assertEquals(',', schema.getColumnSeparator());

        schema = schema.withColumnSeparator("[|]");
        assertEquals("[|]", schema.getColumnSeparatorString());
        assertEquals('[', schema.getColumnSeparator());
        assertSame(schema, schema.withColumnSeparator("[|]"));
        assertTrue(schema.toString().contains("columnSeparator='[|]'"));

        // char variant must reset, even if first character is the same
        schema = schema.withColumnSeparator('[');
        assertEquals("[", schema.getColumnSeparatorString());
        assertEquals('[', schema.getColumnSeparator());
        assertSame(schema, schema.withColumnSeparator('['));
        assertSame(schema, schema.withColumnSeparator("["));
    }

    @SuppressWarnings("deprecation")
    @Test
    public void testBuilderSeparator() throws Exception
    {
        CsvSchema.Builder b = CsvSchema.builder();
        assertEquals(",", b.build().getColumnSeparatorString());
        CsvSchema schema = b.setColumnSeparator("||").build();
        assertEquals("||", schema.getColumnSeparatorString());
        assertEquals('|', schema.getColumnSeparator());
        assertEquals("||", schema.rebuild().build().getColumnSeparatorString());
        assertEquals("|", schema.rebuild().setColumnSeparator('|').build().getColumnSeparatorString());
        assertEquals("|", b.setColumnSeparator("|").build().getColumnSeparatorString());
    }

    @Test
    public void testSeparatorRetainedByMutants() throws Exception
    {
        final CsvSchema schema = CsvSchema.builder()
                .addColumn("b").addColumn("a")
                .setColumnSeparator("[|]")
                .build();
        final CsvSchema[] variants = {
                schema.withUseHeader(true), schema.withHeader(), schema.withHeader().withoutHeader(),
                schema.withColumnReordering(true), schema.withStrictHeaders(true),
                schema.withSkipFirstDataRow(true), schema.withAllowComments(true),
                schema.withComments(), schema.withComments().withoutComments(),
                schema.withQuoteChar('\''), schema.withoutQuoteChar(),
                schema.withEscapeChar('\\'), schema.withEscapeChar('\\').withoutEscapeChar(),
                schema.withArrayElementSeparator("/"), schema.withoutArrayElementSeparator(),
                schema.withLineSeparator("\r\n"), schema.withNullValue("null"),
                schema.withoutColumns(), schema.withAnyPropertyName("any"),
                schema.withMaxColumns(5), schema.withMaxColumns(5).rebuild().build(),
                schema.withColumnsFrom(CsvSchema.builder().addColumn("c").build()),
                schema.withColumn("a", c -> c.withType(CsvSchema.ColumnType.NUMBER)),
                schema.withColumn(0, c -> c.withName("x")),
                schema.sortedBy("a"), schema.sortedBy(Comparator.naturalOrder()),
                schema.rebuild().build(), new CsvSchema.Builder(schema).build()
        };
        for (int i = 0; i < variants.length; ++i) {
            assertNotSame(schema, variants[i], "variant #" + i);
            assertEquals("[|]", variants[i].getColumnSeparatorString(), "variant #" + i);
        }
    }

    @Test
    public void testInvalidSeparators() throws Exception
    {
        for (String sep : new String[] { null, "" }) {
            assertThrows(IllegalArgumentException.class,
                    () -> CsvSchema.emptySchema().withColumnSeparator(sep));
            assertThrows(IllegalArgumentException.class,
                    () -> CsvSchema.builder().setColumnSeparator(sep));
        }
    }

    @Test
    public void testSchemaSerialization() throws Exception
    {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(CsvSchema.emptySchema().withColumnSeparator("[|]"));
        }
        assertEquals("[|]", _deserialize(bytes.toByteArray()).getColumnSeparatorString());
    }

    // Schema written by version without separator String: must use the character
    @SuppressWarnings("deprecation")
    @Test
    public void testPre34SchemaSerialization() throws Exception
    {
        // `CsvSchema.emptySchema().withColumnSeparator(';')`, as written by 3.3
        final String SER =
                "rO0ABXNyACZ0b29scy5qYWNrc29uLmRhdGFmb3JtYXQuY3N2LkNzdlNjaGVtYQAAAAAAAAADAgALQwAQ"
                + "X2NvbHVtblNlcGFyYXRvckkAC19lc2NhcGVDaGFySQAJX2ZlYXR1cmVzSQALX21heENvbHVtbnNJAApf"
                + "cXVvdGVDaGFyTAAQX2FueVByb3BlcnR5TmFtZXQAEkxqYXZhL2xhbmcvU3RyaW5nO0wAFl9hcnJheUVs"
                + "ZW1lbnRTZXBhcmF0b3JxAH4AAVsACF9jb2x1bW5zdAAwW0x0b29scy9qYWNrc29uL2RhdGFmb3JtYXQv"
                + "Y3N2L0NzdlNjaGVtYSRDb2x1bW47TAAOX2NvbHVtbnNCeU5hbWV0AA9MamF2YS91dGlsL01hcDtbAA5f"
                + "bGluZVNlcGFyYXRvcnQAAltDWwAKX251bGxWYWx1ZXEAfgAEeHAAO/////8AAAAAAAGGnwAAACJwdAAB"
                + "O3VyADBbTHRvb2xzLmphY2tzb24uZGF0YWZvcm1hdC5jc3YuQ3N2U2NoZW1hJENvbHVtbjvSIfrNx+U4"
                + "DQIAAHhwAAAAAHNyABFqYXZhLnV0aWwuQ29sbFNlcleOq7Y6G6gRAwABSQADdGFneHAAAAADdwQAAAAA"
                + "eHVyAAJbQ7AmZrDiXYSsAgAAeHAAAAABAApw";
        CsvSchema schema = _deserialize(Base64.getDecoder().decode(SER));
        assertEquals(";", schema.getColumnSeparatorString());
        assertEquals(';', schema.getColumnSeparator());
        for (CsvSchema s : new CsvSchema[] { schema.withHeader(), schema.withQuoteChar('\''),
                schema.sortedBy("a"), schema.rebuild().build() }) {
            assertEquals(";", s.getColumnSeparatorString());
        }
        assertSame(schema, schema.withColumnSeparator(';'));
        assertEquals(";;", schema.withColumnSeparator(";;").getColumnSeparatorString());
        _verifyRead("a;b\n", schema, List.of("a", "b"));
    }

    private CsvSchema _deserialize(byte[] ser) throws Exception {
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(ser))) {
            return (CsvSchema) in.readObject();
        }
    }

    /*
    /**********************************************************************
    /* Test methods, reading
    /**********************************************************************
     */

    @Test
    public void testReadWithHeader() throws Exception
    {
        final String CSV = "c[|]a[|]b\n3[|]\"x[|]y\"[|]2\n[|][|]\n";
        try (var it = MAPPER.readerFor(Abc.class)
                .with(CsvSchema.emptySchema().withHeader().withColumnSeparator("[|]"))
                .<Abc>readValues(CSV)) {
            Abc v = it.nextValue();
            assertEquals("x[|]y", v.a);
            assertEquals("2", v.b);
            assertEquals("3", v.c);
            v = it.nextValue();
            assertEquals("", v.a);
            assertEquals("", v.b);
            assertEquals("", v.c);
            assertFalse(it.hasNextValue());
        }

        // and with reordering of existing columns
        Abc v = MAPPER.readerFor(Abc.class)
                .with(MAPPER.schemaFor(Abc.class).withHeader().withColumnReordering(true)
                        .withColumnSeparator("[|]"))
                .readValue("c[|]a[|]b\n3[|]\"x[|]y\"[|]2");
        assertEquals("x[|]y", v.a);
        assertEquals("2", v.b);
        assertEquals("3", v.c);
    }

    @Test
    public void testReadSimple() throws Exception
    {
        final CsvSchema schema = _schema("[|]");
        for (String lf : new String[] { "\n", "\r", "\r\n" }) {
            _verifyRead("a[|]b" + lf + "[|]" + lf + "[|]c[|]" + lf + "\"d\"[|]\"\"[|]\"e\"\"[|]\"" + lf, schema,
                    List.of("a", "b"), List.of("", ""), List.of("", "c", ""), List.of("d", "", "e\"[|]"));
        }
        // and without trailing linefeed
        _verifyRead("a[|]b", schema, List.of("a", "b"));
        _verifyRead("a[|]", schema, List.of("a", ""));
        _verifyRead("\"a\"[|]", schema, List.of("a", ""));
        _verifyRead("[|]", schema, List.of("", ""));
    }

    @Test
    public void testReadPartialMatches() throws Exception
    {
        final CsvSchema schema = _schema("[|]");
        _verifyRead("a[", schema, List.of("a["));
        _verifyRead("[", schema, List.of("["));
        _verifyRead("[|", schema, List.of("[|"));
        _verifyRead("a[|\nb[\n[\n[|\n", schema,
                List.of("a[|"), List.of("b["), List.of("["), List.of("[|"));
        _verifyRead("a[[|]b", schema, List.of("a[", "b"));
        _verifyRead("[[|]b", schema, List.of("[", "b"));
        _verifyRead("a[|[|]b", schema, List.of("a[|", "b"));
        _verifyRead("[|[|][|", schema, List.of("[|", "[|"));
        _verifyRead("a[|]]|[b|][|]c", schema, List.of("a", "]|[b|]", "c"));
        _verifyRead("a[|]|][|]c", schema, List.of("a", "|]", "c"));
    }

    @Test
    public void testReadOverlapping() throws Exception
    {
        final CsvSchema schema = _schema("||");
        _verifyRead("a||b", schema, List.of("a", "b"));
        _verifyRead("a|b||c|", schema, List.of("a|b", "c|"));
        // left-most match is used
        _verifyRead("a|||b", schema, List.of("a", "|b"));
        _verifyRead("a||||b", schema, List.of("a", "", "b"));
        _verifyRead("|||", schema, List.of("", "|"));
        _verifyRead("a|\n|\n", schema, List.of("a|"), List.of("|"));
        _verifyRead("xaaaabyaabz", _schema("aab"), List.of("xaa", "y", "z"));
    }

    @Test
    public void testReadWhitespaceSeparators() throws Exception
    {
        for (boolean trim : new boolean[] { false, true }) {
            CsvSchema schema = _schema(" | ");
            _verifyRead("a | b | c\n", schema, trim, List.of("a", "b", "c"));
            _verifyRead(" | b | \n", schema, trim, List.of("", "b", ""));
            _verifyRead(" |  |  | ", schema, trim, List.of("", "", "", ""));
            _verifyRead("\"a\" | \"b | \" | c\n", schema, trim, List.of("a", "b | ", "c"));
            // extra space around quoted values
            _verifyRead("  \"a\"   |   \"b\"  \n", schema, trim, List.of("a", "b"));
            _verifyRead("a |b| c | d\n", schema, trim, List.of("a |b| c", "d"));

            schema = _schema("\t\t");
            _verifyRead("a\t\tb\t\t\t\tc\n", schema, trim, List.of("a", "b", "", "c"));
            _verifyRead("\t\t\"b\"\t\t\n", schema, trim, List.of("", "b", ""));
            _verifyRead("\t\"b\"\t\t \t\"c\"\t\n", schema, trim, List.of("b", "c"));
            _verifyRead("a\tb\t\tc\n", schema, trim, List.of("a\tb", "c"));
        }
        _verifyRead("  a  | \t b \n", _schema(" | "), false, List.of("  a ", "\t b "));
        _verifyRead("  a  | \t b \n", _schema(" | "), true, List.of("a", "b"));
        _verifyRead("\t\n \t\t\t\n", _schema("\t\t"), false, List.of("\t"), List.of(" ", "\t"));
        _verifyRead("\t\n \t\t\t\n", _schema("\t\t"), true, List.of(""), List.of("", ""));
    }

    @Test
    public void testReadTrimSpaces() throws Exception
    {
        _verifyRead("  a [|] \"b \" [|]  [ [|]  [|] c", _schema("[|]"), true,
                List.of("a", "b ", "[", "", "c"));
    }

    @Test
    public void testReadSkipEmpty() throws Exception
    {
        final Set<CsvReadFeature> lines = EnumSet.of(CsvReadFeature.SKIP_EMPTY_LINES);
        final Set<CsvReadFeature> rows = EnumSet.of(CsvReadFeature.SKIP_EMPTY_ROWS);
        final Set<CsvReadFeature> both = EnumSet.of(CsvReadFeature.SKIP_EMPTY_LINES,
                CsvReadFeature.SKIP_EMPTY_ROWS);

        CsvSchema schema = _schema("||");
        String csv = "\n||||\na||b\n  \n||\n|\n|||\n||||c\r\n||\r\n||||";
        _verifyRead(csv, schema, lines, List.of("", "", ""), List.of("a", "b"), List.of("", ""),
                List.of("|"), List.of("", "|"), List.of("", "", "c"), List.of("", ""), List.of("", "", ""));
        _verifyRead(csv, schema, rows, List.of("a", "b"), List.of("  "),
                List.of("|"), List.of("", "|"), List.of("", "", "c"));
        _verifyRead(csv, schema, both, List.of("a", "b"),
                List.of("|"), List.of("", "|"), List.of("", "", "c"));

        // Leading space of separator is not skippable
        schema = _schema(" | ");
        csv = " | \n \n | b\n |  | \n |  | c\n | ";
        _verifyRead(csv, schema, lines, List.of("", ""), List.of("", "b"), List.of("", "", ""),
                List.of("", "", "c"), List.of("", ""));
        _verifyRead(csv, schema, rows, List.of(" "), List.of("", "b"), List.of("", "", "c"));
        _verifyRead(csv, schema, both, List.of("", "b"), List.of("", "", "c"));
        _verifyRead(csv, schema.withComments(), both, List.of("", "b"), List.of("", "", "c"));
    }

    @Test
    public void testReadComments() throws Exception
    {
        _verifyRead("# x||y\na||#b\n  # z\n||c\n", _schema("||").withComments(),
                List.of("a", "#b"), List.of("", "c"));
        _verifyRead("# x | y\n | b\n # z\nc | d\n", _schema(" | ").withComments(),
                List.of("", "b"), List.of("c", "d"));
    }

    @Test
    public void testReadEscapes() throws Exception
    {
        CsvSchema schema = _schema("||").withEscapeChar('\\');
        _verifyRead("a\\||b||\\|||\"c\\\"||\"||\\|\\|\n", schema,
                List.of("a||b", "|", "c\"||", "||"));
        _verifyRead("a|\\|b||c\n", schema, List.of("a||b", "c"));
    }

    @Test
    public void testReadUnexpectedAfterQuoted() throws Exception
    {
        for (String csv : new String[] { "\"a\"[|b", "\"a\"[", "\"a\" [[|]b" }) {
            for (int chunk : new int[] { 1, 100 }) {
                StreamReadException e = assertThrows(StreamReadException.class,
                        () -> _read(new ChunkedReader(csv, chunk), _schema("[|]"), Set.of()));
                verifyException(e, "Unexpected character ('['");
                verifyException(e, "Expected column separator character (\"[|]\") or end-of-line");
            }
        }
        // no change for single-character separators
        StreamReadException e = assertThrows(StreamReadException.class,
                () -> _read(new StringReader("\"a\"b"), _schema("|"), Set.of()));
        verifyException(e, "Expected column separator character ('|' (code 124)) or end-of-line");
    }

    // Separator, partial match at every offset around input buffer boundary
    @Test
    public void testReadAroundBufferBoundary() throws Exception
    {
        for (String sep : new String[] { "[|]", " | ", "||", "\t\t" }) {
            final CsvSchema schema = _schema(sep);
            final String partial = sep.substring(0, sep.length() - 1);
            for (int len = INPUT_BUFFER_LEN - 12; len <= INPUT_BUFFER_LEN + 2; ++len) {
                final String pad = "x".repeat(len);
                // unquoted, quoted, empty, first on line
                _verifyBigRead(pad + sep + "b" + sep + "\nc" + sep + "d\n", schema,
                        List.of(pad, "b", ""), List.of("c", "d"));
                _verifyBigRead("\"" + pad + "\"" + sep + sep + "b\n", schema,
                        List.of(pad, "", "b"));
                _verifyBigRead(pad + "\n" + sep + "b\n", schema,
                        List.of(pad), List.of("", "b"));
                _verifyBigRead(pad + "\n" + sep + sep + "\n" + sep + "b\n", schema,
                        EnumSet.of(CsvReadFeature.SKIP_EMPTY_ROWS, CsvReadFeature.SKIP_EMPTY_LINES),
                        List.of(pad), List.of("", "b"));
                // partial ones
                _verifyBigRead(pad + partial + "y" + sep + "b\n", schema,
                        List.of(pad + partial + "y", "b"));
                _verifyBigRead(pad + partial, schema, List.of(pad + partial));
                _verifyBigRead(pad + "\n" + partial + "y" + sep + "b\n", schema,
                        EnumSet.of(CsvReadFeature.SKIP_EMPTY_ROWS),
                        List.of(pad), List.of(partial + "y", "b"));
            }
        }
    }

    // Separators longer than the input buffer
    @Test
    public void testReadLongSeparator() throws Exception
    {
        for (int len : new int[] { INPUT_BUFFER_LEN - 1, INPUT_BUFFER_LEN, INPUT_BUFFER_LEN + 1,
                3 * INPUT_BUFFER_LEN }) {
            final String sep = "-".repeat(len - 1) + ">";
            final String partial = sep.substring(1);
            _verifyBigRead("a" + sep + "\"b\"" + sep + sep + partial + "\n" + partial, _schema(sep),
                    List.of("a", "b", "", partial), List.of(partial));
        }
    }

    @Test
    public void testLocations() throws Exception
    {
        for (int len : new int[] { 1, INPUT_BUFFER_LEN - 3, INPUT_BUFFER_LEN - 2,
                INPUT_BUFFER_LEN - 1, INPUT_BUFFER_LEN }) {
            final String first = "x".repeat(len);
            final String csv = first + "[|]b[|][|]\"c\"[|]\nd[|]e";
            for (int chunk : new int[] { 1, 2, 3, 10_000 }) {
                try (JsonParser p = MAPPER.reader().with(_schema("[|]"))
                        .createParser(new ChunkedReader(csv, chunk))) {
                    assertToken(JsonToken.START_ARRAY, p.nextToken());
                    _verifyLocation(p, first, 0, len + 2, 1, 0);
                    _verifyLocation(p, "b", len + 3, len + 6, 1, 0);
                    // for empty value, location of the following separator
                    _verifyLocation(p, "", len + 7, len + 9, 1, 0);
                    _verifyLocation(p, "c", len + 10, len + 15, 1, 0);
                    assertToken(JsonToken.VALUE_STRING, p.nextToken());
                    assertEquals("", p.getString());
                    assertToken(JsonToken.END_ARRAY, p.nextToken());
                    assertToken(JsonToken.START_ARRAY, p.nextToken());
                    final int row = len + 17;
                    _verifyLocation(p, "d", row, row + 3, 2, row);
                    assertToken(JsonToken.VALUE_STRING, p.nextToken());
                    assertEquals("e", p.getString());
                    assertEquals(row + 4, p.currentTokenLocation().getCharOffset());
                    assertEquals(5, p.currentTokenLocation().getColumnNr());
                    assertToken(JsonToken.END_ARRAY, p.nextToken());
                    assertNull(p.nextToken());
                }
            }
        }
    }

    // @param start Offset of the first character of the value
    // @param last Offset of the last character consumed
    private void _verifyLocation(JsonParser p, String value, int start, int last,
            int row, int rowStart)
    {
        assertToken(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals(value, p.getString());
        TokenStreamLocation loc = p.currentTokenLocation();
        assertEquals(start, loc.getCharOffset());
        assertEquals(row, loc.getLineNr());
        assertEquals(1 + start - rowStart, loc.getColumnNr());
        loc = p.currentLocation();
        assertEquals(last, loc.getCharOffset());
        assertEquals(row, loc.getLineNr());
        // NOTE: column is that of the next character
        assertEquals(2 + last - rowStart, loc.getColumnNr());
    }

    // Must not modify content passed by caller
    @Test
    public void testReadCharArrayNotModified() throws Exception
    {
        final String csv = "##" + "x".repeat(INPUT_BUFFER_LEN - 1) + "[|]b[|]c##";
        final char[] ch = csv.toCharArray();
        try (JsonParser p = MAPPER.reader().with(_schema("[|]")).createParser(ch, 2, ch.length - 4)) {
            assertEquals(List.of(List.of("x".repeat(INPUT_BUFFER_LEN - 1), "b", "c")), _readAll(p));
        }
        assertEquals(csv, new String(ch));
    }

    // Limit must be enforced while reading, not only at the end of input, even if
    // all buffer boundaries are within separators
    @Test
    public void testReadMaxDocumentLength() throws Exception
    {
        final int maxLen = 10_000;
        final CsvMapper mapper = mapperBuilder(CsvFactory.builder()
                .streamReadConstraints(StreamReadConstraints.builder()
                        .maxDocumentLength(maxLen).build())
                .build()).build();
        for (String sep : SEPARATORS) {
            final String csv = sep.repeat(100_000);
            for (int chunk : new int[] { 1, 7, Integer.MAX_VALUE }) {
                final int[] charsRead = new int[1];
                final Reader src = new ChunkedReader(csv, chunk) {
                    @Override
                    public int read(char[] buf, int offset, int len) throws IOException {
                        int count = super.read(buf, offset, len);
                        charsRead[0] += Math.max(0, count);
                        return count;
                    }
                };
                try (JsonParser p = mapper.reader().with(_schema(sep)).createParser(src)) {
                    while (p.nextToken() != null) { }
                    fail("Should not pass");
                } catch (StreamConstraintsException e) {
                    verifyException(e, "Document length");
                    verifyException(e, "exceeds the maximum allowed (");
                }
                assertTrue(charsRead[0] <= maxLen + 2 * INPUT_BUFFER_LEN,
                        "Separator '" + sep + "', chunk size " + chunk + ", read: " + charsRead[0]);
            }
        }
    }

    /*
    /**********************************************************************
    /* Test methods, writing
    /**********************************************************************
     */

    @Test
    public void testWriteScalars() throws Exception
    {
        assertEquals("a[|]1[|]-2[|]3[|]1.5[|]0.25[|]2.50[|]true[|]false[|]raw[|]z\n",
                _writeScalars(MAPPER, _schema("[|]")));
        assertEquals("a[|]1[|]-2[|]3[|]1.5[|]0.25[|]2.50[|]true[|]false[|]raw[|]z\n",
                _writeScalars(mapperBuilder(CsvFactory.builder()
                        .enable(StreamWriteFeature.USE_FAST_DOUBLE_WRITER).build()).build(),
                    _schema("[|]")));
        assertEquals("\"a\"||\"1\"||\"-2\"||\"3\"||\"1.5\"||\"0.25\"||\"2.50\"||true||false||raw||\"z\"\n",
                _writeScalars(mapperBuilder()
                        .enable(CsvWriteFeature.ALWAYS_QUOTE_STRINGS, CsvWriteFeature.ALWAYS_QUOTE_NUMBERS)
                        .build(), _schema("||")));
    }

    private String _writeScalars(CsvMapper mapper, CsvSchema schema) throws Exception
    {
        StringWriter sw = new StringWriter();
        try (JsonGenerator g = mapper.writer().with(schema).createGenerator(sw)) {
            g.writeStartArray();
            g.writeString("a");
            g.writeNumber(1);
            g.writeNumber(-2L);
            g.writeNumber(BigInteger.valueOf(3));
            g.writeNumber(1.5f);
            g.writeNumber(0.25d);
            g.writeNumber(new BigDecimal("2.50"));
            g.writeBoolean(true);
            g.writeBoolean(false);
            g.writeRawValue("raw");
            g.writeString("z".toCharArray(), 0, 1);
            g.writeEndArray();
        }
        return sw.toString();
    }

    @Test
    public void testWriteOutOfOrderAndMissing() throws Exception
    {
        CsvSchema schema = CsvSchema.builder()
                .addColumn("a").addColumn("b").addColumn("c").addColumn("d").addColumn("e")
                .setColumnSeparator("[|]").setUseHeader(true).build();
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("d", 4);
        row.put("b", true);
        row.put("a", 1.5);
        assertEquals("a[|]b[|]c[|]d[|]e\n1.5[|]true[|][|]4[|]\n",
                MAPPER.writer(schema).writeValueAsString(row));
        assertEquals("a[|]b[|]c[|]d[|]e\n1.5[|]true[|][|]4\n",
                MAPPER.writer(schema).with(CsvWriteFeature.OMIT_MISSING_TAIL_COLUMNS)
                    .writeValueAsString(row));
    }

    // Value with the first character of the separator needs quoting; with others does not
    @Test
    public void testWriteQuoting() throws Exception
    {
        // Loose check quotes more than necessary, so use separator where it does not
        CsvSchema schema = _schema("a~~");
        String[] row = { "~~", "za", "z~", "bcd" };
        // NOTE: in loose mode anything up to and including 'a' is quoted
        assertEquals("~~a~~\"za\"a~~z~a~~bcd\n", _write(MAPPER, schema, row));

        final CsvMapper strict = mapperBuilder()
                .enable(CsvWriteFeature.STRICT_CHECK_FOR_QUOTING).build();
        row = new String[] { "a|", "|", "||", "b", "[", "a]" };
        assertEquals("\"a|\"||\"|\"||\"||\"||b||[||a]\n", _write(strict, _schema("||"), row));
        assertEquals("a|[|]|[|]||[|]b[|]\"[\"[|]a]\n", _write(strict, _schema("[|]"), row));
        assertEquals("a|[|]|[|]||[|]b[|]\"[\"[|]a]\n",
                _write(strict, _schema("[|]").withEscapeChar('\\'), row));

        // no quoting if disabled
        assertEquals("a|[|]|[|]||[|]b[|][[|]a]\n",
                _write(MAPPER, _schema("[|]").withoutQuoteChar(), row));

        assertEquals("\"\"[|]b\n", _write(mapperBuilder()
                .enable(CsvWriteFeature.ALWAYS_QUOTE_EMPTY_STRINGS).build(),
                _schema("[|]"), "", "b"));
    }

    // Separator, values at every offset around output buffer boundary
    @Test
    public void testWriteAroundBufferBoundary() throws Exception
    {
        final CsvMapper fastDoubles = mapperBuilder(CsvFactory.builder()
                .enable(StreamWriteFeature.USE_FAST_DOUBLE_WRITER).build()).build();
        final CsvMapper quoting = mapperBuilder(CsvFactory.builder()
                .enable(StreamWriteFeature.USE_FAST_DOUBLE_WRITER).build())
                .enable(CsvWriteFeature.ALWAYS_QUOTE_NUMBERS).build();
        final Object[] values = { Integer.MIN_VALUE, Long.MIN_VALUE, -1.1754944E-38f,
                -2.2250738585072014E-308, new BigDecimal("1234567890.0987654321"),
                BigInteger.TEN.pow(30), true, null, "text", "" };

        for (String sep : new String[] { ";", "[|]", "=".repeat(31), "=".repeat(32), "=".repeat(33),
                "=".repeat(OUTPUT_BUFFER_LEN + 100) }) {
            // NOTE: need columns, as `null`s not written for schema-less arrays
            final CsvSchema schema = CsvSchema.builder()
                    .addColumn("a").addColumn("b").addColumn("c")
                    .setColumnSeparator(sep).setNullValue("N/A").build();
            for (int len = OUTPUT_BUFFER_LEN - 70; len <= OUTPUT_BUFFER_LEN + 2; ++len) {
                final String pad = "x".repeat(len);
                for (Object value : values) {
                    final String str = (value == null) ? "N/A" : value.toString();
                    final String exp = pad + sep + str + sep + str + "\n";
                    final Object[] row = { new RawValueHolder(pad), value, value };
                    assertEquals(exp, _writeRow(MAPPER, schema, row));
                    if (value instanceof Number) {
                        assertEquals(exp, _writeRow(fastDoubles, schema, row));
                        assertEquals(pad + sep + '"' + str + '"' + sep + '"' + str + "\"\n",
                                _writeRow(quoting, schema, row));
                    }
                }
            }
        }
    }

    // Marker for value to write as-is
    static class RawValueHolder {
        final String value;

        RawValueHolder(String v) { value = v; }
    }

    private String _writeRow(CsvMapper mapper, CsvSchema schema, Object[] row) throws Exception
    {
        StringWriter sw = new StringWriter();
        try (JsonGenerator g = mapper.writer().with(schema).createGenerator(sw)) {
            g.writeStartObject();
            int ix = 0;
            for (Object value : row) {
                g.writeName(schema.columnName(ix++));
                if (value instanceof RawValueHolder raw) {
                    g.writeRawValue(raw.value);
                } else {
                    g.writePOJO(value);
                }
            }
            g.writeEndObject();
        }
        return sw.toString();
    }

    /*
    /**********************************************************************
    /* Test methods, round-trip
    /**********************************************************************
     */

    @Test
    public void testPojoRoundTrip() throws Exception
    {
        for (String sep : SEPARATORS) {
            CsvSchema schema = MAPPER.schemaFor(Abc.class).withHeader().withColumnSeparator(sep);
            String csv = MAPPER.writer(schema).writeValueAsString(
                    new Abc("x" + sep + "y", sep.substring(0, 1), ""));
            assertEquals("a" + sep + "b" + sep + "c\n",
                    csv.substring(0, csv.indexOf('\n') + 1).replace("\"", ""));
            Abc result = MAPPER.readerFor(Abc.class).with(schema).readValue(csv);
            assertEquals("x" + sep + "y", result.a);
            assertEquals(sep.substring(0, 1), result.b);
            assertEquals("", result.c);
        }
    }

    @Test
    public void testRandomRoundTrip() throws Exception
    {
        final CsvMapper strict = mapperBuilder()
                .enable(CsvWriteFeature.STRICT_CHECK_FOR_QUOTING).build();
        final Random rnd = new Random(14);
        for (String sep : SEPARATORS) {
            final String alphabet = sep + "z\"";
            for (int i = 0; i < 500; ++i) {
                String[] row = new String[2 + rnd.nextInt(4)];
                for (int j = 0; j < row.length; ++j) {
                    row[j] = _random(rnd, alphabet, 6);
                }
                for (CsvMapper mapper : new CsvMapper[] { MAPPER, strict }) {
                    for (CsvSchema schema : new CsvSchema[] {
                            _schema(sep), _schema(sep).withEscapeChar('\\') }) {
                        _verifyRead(_write(mapper, schema, row), schema, List.of(row));
                    }
                }
            }
        }
    }

    // Unquoted content must be split same as with `String.split()`
    @Test
    public void testRandomUnquotedRead() throws Exception
    {
        final Random rnd = new Random(41);
        for (String sep : SEPARATORS) {
            for (int i = 0; i < 1000; ++i) {
                String csv = _random(rnd, sep + sep + "z", 20) + "z";
                _verifyRead(csv, _schema(sep), List.of(csv.split(Pattern.quote(sep), -1)));
            }
        }
    }

    private static String _random(Random rnd, String alphabet, int maxLen) {
        StringBuilder sb = new StringBuilder();
        for (int i = rnd.nextInt(maxLen + 1); i > 0; --i) {
            sb.append(alphabet.charAt(rnd.nextInt(alphabet.length())));
        }
        return sb.toString();
    }

    /*
    /**********************************************************************
    /* Helper methods
    /**********************************************************************
     */

    private static CsvSchema _schema(String sep) {
        return CsvSchema.emptySchema().withColumnSeparator(sep);
    }

    private String _write(CsvMapper mapper, CsvSchema schema, String... row) throws Exception {
        return mapper.writer(schema).writeValueAsString(row);
    }

    @SafeVarargs
    private void _verifyRead(String csv, CsvSchema schema, List<String>... expRows) throws Exception {
        _verifyRead(csv, schema, Set.of(), expRows);
    }

    @SafeVarargs
    private void _verifyRead(String csv, CsvSchema schema, boolean trim,
            List<String>... expRows) throws Exception
    {
        _verifyRead(csv, schema, trim ? Set.of(CsvReadFeature.TRIM_SPACES) : Set.of(), expRows);
    }

    // Verifies with all kinds of input sources
    @SafeVarargs
    private void _verifyRead(String csv, CsvSchema schema, Set<CsvReadFeature> features,
            List<String>... expRows) throws Exception
    {
        final List<List<String>> exp = List.of(expRows);
        for (int chunk : new int[] { 1, 2, 3, Integer.MAX_VALUE }) {
            assertEquals(exp, _read(new ChunkedReader(csv, chunk), schema, features),
                    () -> "Chunk size " + chunk + ", input: " + csv);
        }
        final var r = MAPPER.reader().with(schema)
                .withFeatures(features.toArray(new CsvReadFeature[0]));
        final byte[] bytes = csv.getBytes(StandardCharsets.UTF_8);
        try (JsonParser p = r.createParser(csv)) {
            assertEquals(exp, _readAll(p));
        }
        try (JsonParser p = r.createParser(csv.toCharArray())) {
            assertEquals(exp, _readAll(p));
        }
        try (JsonParser p = r.createParser(bytes)) {
            assertEquals(exp, _readAll(p));
        }
        try (JsonParser p = r.createParser(new ByteArrayInputStream(bytes))) {
            assertEquals(exp, _readAll(p));
        }
    }

    @SafeVarargs
    private void _verifyBigRead(String csv, CsvSchema schema, List<String>... expRows) throws Exception {
        _verifyBigRead(csv, schema, Set.of(), expRows);
    }

    @SafeVarargs
    private void _verifyBigRead(String csv, CsvSchema schema, Set<CsvReadFeature> features,
            List<String>... expRows) throws Exception
    {
        final List<List<String>> exp = List.of(expRows);
        for (int chunk : new int[] { 1, 7, INPUT_BUFFER_LEN - 1, Integer.MAX_VALUE }) {
            assertEquals(exp, _read(new ChunkedReader(csv, chunk), schema, features));
        }
        try (JsonParser p = MAPPER.reader().with(schema)
                .withFeatures(features.toArray(new CsvReadFeature[0]))
                .createParser(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)))) {
            assertEquals(exp, _readAll(p));
        }
    }

    private List<List<String>> _read(Reader src, CsvSchema schema, Set<CsvReadFeature> features)
        throws Exception
    {
        try (JsonParser p = MAPPER.reader().with(schema)
                .withFeatures(features.toArray(new CsvReadFeature[0]))
                .createParser(src)) {
            return _readAll(p);
        }
    }

    private List<List<String>> _readAll(JsonParser p) throws Exception
    {
        List<List<String>> rows = new ArrayList<>();
        JsonToken t;
        while ((t = p.nextToken()) != null) {
            assertToken(JsonToken.START_ARRAY, t);
            List<String> row = new ArrayList<>();
            while ((t = p.nextToken()) != JsonToken.END_ARRAY) {
                assertToken(JsonToken.VALUE_STRING, t);
                row.add(p.getString());
            }
            rows.add(row);
        }
        return rows;
    }
}
