package tools.jackson.dataformat.yaml.constraints;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.exc.StreamConstraintsException;

import tools.jackson.dataformat.yaml.ModuleTestBase;
import tools.jackson.dataformat.yaml.YAMLFactory;
import tools.jackson.dataformat.yaml.YAMLMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests for enforcement of {@link StreamReadConstraints#getMaxBigDecimalScale()}
 * by YAML parser: see [dataformats-text#841].
 */
public class YAMLBigDecimalScaleTest extends ModuleTestBase
{
    private final static String[] OVER_LIMIT = {
            "1.0e+102", "1.0e-100", "1.0e+10000000", "1.0e-10000000"
    };

    private final YAMLMapper MAPPER = new YAMLMapper();

    private final YAMLMapper LIMITED_MAPPER = new YAMLMapper(YAMLFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder()
                    .maxBigDecimalScale(100).build())
            .build());

    @Test
    public void unlimitedByDefault() throws Exception
    {
        for (String num : OVER_LIMIT) {
            _verifyAccessible(MAPPER, num);
        }
    }

    @Test
    public void withinLimit() throws Exception
    {
        for (String num : new String[] { "0.25", "1.0e+101", "1.0e-99" }) {
            _verifyAccessible(LIMITED_MAPPER, num);
        }
    }

    @Test
    public void overLimit() throws Exception
    {
        for (String num : OVER_LIMIT) {
            try (JsonParser p = LIMITED_MAPPER.createParser(num)) {
                assertEquals(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                // Not yet decoded: exposed as String
                assertEquals(num, p.getNumberValueDeferred());
                _verifyScaleTooBig(p::getDecimalValue);
                // but now is decoded
                _verifyScaleTooBig(p::getNumberValueDeferred);
                _verifyScaleTooBig(p::getNumberValue);
                _verifyScaleTooBig(p::getNumberValueExact);
                // No failure if `BigDecimal` not exposed
                assertEquals(num, p.getString());
                assertEquals(Double.parseDouble(num), p.getDoubleValue());
            }
        }
    }

    private void _verifyAccessible(YAMLMapper mapper, String num) throws Exception
    {
        final BigDecimal exp = new BigDecimal(num);
        try (JsonParser p = mapper.createParser(num)) {
            assertEquals(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals(exp, p.getDecimalValue());
            assertEquals(exp, p.getNumberValueDeferred());
            assertEquals(exp, p.getNumberValue());
            assertEquals(exp, p.getNumberValueExact());
        }
    }

    private void _verifyScaleTooBig(Executable access)
    {
        StreamConstraintsException e = assertThrows(StreamConstraintsException.class, access);
        verifyException(e, "BigDecimal scale");
        verifyException(e, "exceeds the maximum allowed (100");
    }
}
