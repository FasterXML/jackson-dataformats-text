package tools.jackson.dataformat.toml.constraints;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.exc.StreamConstraintsException;

import tools.jackson.dataformat.toml.TomlFactory;
import tools.jackson.dataformat.toml.TomlMapper;
import tools.jackson.dataformat.toml.TomlMapperTestBase;
import tools.jackson.dataformat.toml.TomlStreamReadException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for enforcement of {@link StreamReadConstraints#getMaxBigDecimalScale()}
 * by TOML parser: see [dataformats-text#841].
 */
public class TomlBigDecimalScaleTest extends TomlMapperTestBase
{
    private final TomlMapper MAPPER = newTomlMapper();

    private final TomlMapper LIMITED_MAPPER = newTomlMapper(TomlFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder()
                    .maxBigDecimalScale(100).build())
            .build());

    static class DecimalValue {
        public BigDecimal v;
    }

    static class DoubleValue {
        public double v;
    }

    @Test
    public void unlimitedByDefault() throws Exception
    {
        for (String num : new String[] { "1e101", "1e-101", "1e10000000" }) {
            assertEquals(new BigDecimal(num),
                    MAPPER.readValue("v = " + num, DecimalValue.class).v);
        }
    }

    @Test
    public void withinLimit() throws Exception
    {
        for (String num : new String[] { "0.25", "1e100", "1e-100" }) {
            assertEquals(new BigDecimal(num),
                    LIMITED_MAPPER.readValue("v = " + num, DecimalValue.class).v);
        }
        // Special values have no scale
        assertEquals(Double.POSITIVE_INFINITY,
                LIMITED_MAPPER.readValue("v = inf", DoubleValue.class).v);
    }

    @Test
    public void overLimit() throws Exception
    {
        for (String num : new String[] { "1e101", "1e-101", "1e10000000", "1e-10_000_000" }) {
            _verifyScaleTooBig("v = " + num, DecimalValue.class);
            // Checked when document is parsed, so regardless of target type
            _verifyScaleTooBig("v = " + num, DoubleValue.class);
        }
    }

    private void _verifyScaleTooBig(String doc, Class<?> target)
    {
        // Same handling as for number length limit: wrapped to add location
        TomlStreamReadException e = assertThrows(TomlStreamReadException.class,
                () -> LIMITED_MAPPER.readValue(doc, target));
        assertInstanceOf(StreamConstraintsException.class, e.getCause());
        assertTrue(e.getMessage().contains("BigDecimal scale"), e.getMessage());
        assertTrue(e.getMessage().contains("exceeds the maximum allowed (100"), e.getMessage());
    }
}
