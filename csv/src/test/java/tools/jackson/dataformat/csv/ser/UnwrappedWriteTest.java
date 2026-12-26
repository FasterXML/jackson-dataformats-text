package tools.jackson.dataformat.csv.ser;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

import tools.jackson.dataformat.csv.*;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class UnwrappedWriteTest extends ModuleTestBase
{
    @JsonPropertyOrder({ "f1", "f2", "f3" })
    static class Inner {
        public String f1;
        public String f2;
        public String f3;
    }

    @JsonPropertyOrder({ "a", "inner" })
    static class Outer {
        public String a;

        @JsonUnwrapped
        public Inner inner = new Inner();
    }

    @JsonPropertyOrder({ "first", "second" })
    static class OuterWithIgnoredProperty {
        @JsonUnwrapped(prefix = "first.")
        @JsonIgnoreProperties("f2")
        public Inner first = new Inner();

        @JsonUnwrapped(prefix = "second.")
        @JsonIgnoreProperties(value = "f2", allowGetters = true)
        public Inner second = new Inner();
    }

    // for [dataformat-csv#125]
    @Test
    public void testWriteUnwrapped() throws Exception
    {
        CsvMapper mapper = mapperForCsv();

        // Set null value to 'null'
        final CsvSchema schema = mapper.schemaFor(Outer.class).withNullValue("null");

        // Create an object. All the fields are NULLs
        String csv = mapper.writer(schema).writeValueAsString(new Outer());
        assertEquals("null,null,null,null", csv.trim());
    }

    // [dataformats-text#77]
    @Test
    public void testIgnoreUnwrappedProperty() throws Exception
    {
        CsvMapper mapper = mapperForCsv();
        OuterWithIgnoredProperty value = new OuterWithIgnoredProperty();
        value.first.f1 = "a";
        value.first.f2 = "ignored";
        value.first.f3 = "b";
        value.second.f1 = "c";
        value.second.f2 = "d";
        value.second.f3 = "e";

        CsvSchema schema = mapper.schemaFor(OuterWithIgnoredProperty.class).withHeader();
        assertEquals("first.f1,first.f3,second.f1,second.f2,second.f3\na,b,c,d,e\n",
                mapper.writer(schema).writeValueAsString(value));
    }
}
