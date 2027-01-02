package com.fasterxml.jackson.dataformat.javaprop;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

// Bytes of 0x80 and above must not be sign-extended when decoding ISO-8859-1
public class Latin1InputTest extends ModuleTestBase
{
    private final JavaPropsMapper MAPPER = newPropertiesMapper();

    private final String TEXT = "caf\u00e9=\u00a3\u00ff\u0080";

    @Test
    public void fromByteArray() throws Exception
    {
        byte[] input = TEXT.getBytes(StandardCharsets.ISO_8859_1);
        _verify(MAPPER.readValue(input, Map.class));
    }

    @Test
    public void fromInputStream() throws Exception
    {
        byte[] input = TEXT.getBytes(StandardCharsets.ISO_8859_1);
        _verify(MAPPER.readValue(new ByteArrayInputStream(input), Map.class));
    }

    private void _verify(Map<?, ?> result)
    {
        assertEquals("\u00a3\u00ff\u0080", result.get("caf\u00e9"));
        assertEquals(1, result.size());
    }
}
