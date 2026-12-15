package com.fasterxml.jackson.dataformat.csv.deser;

import java.io.IOException;
import java.io.StringReader;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.util.BufferRecycler;
import com.fasterxml.jackson.core.util.JsonRecyclerPools;
import com.fasterxml.jackson.core.util.RecyclerPool;
import com.fasterxml.jackson.dataformat.csv.*;

import static org.junit.jupiter.api.Assertions.*;

// The BufferRecycler must go back to the pool also when the parser
// reaches end-of-input, and when closing the input fails
public class ParserReleaseRecyclerTest extends ModuleTestBase
{
    private final RecyclerPool<BufferRecycler> pool = JsonRecyclerPools.newConcurrentDequePool();
    private final CsvMapper mapper = mapperBuilder(CsvFactory.builder().recyclerPool(pool).build()).build();

    @Test
    public void testRecyclerReleasedWhenClosedAfterEndOfInput() throws Exception
    {
        try (JsonParser p = mapper.createParser("a,b\nc,d\n")) {
            while (p.nextToken() != null) { }
        }
        assertEquals(1, pool.pooledCount());
    }

    @Test
    public void testRecyclerReleasedAtEndOfInput() throws Exception
    {
        JsonParser p = mapper.createParser("a,b\nc,d\n");
        while (p.nextToken() != null) { }
        assertTrue(p.isClosed());
        assertEquals(1, pool.pooledCount());
    }

    @Test
    public void testRecyclerReleasedWhenInputCloseFails() throws Exception
    {
        JsonParser p = mapper.createParser(new StringReader("a,b\n") {
            @Override
            public void close() {
                throw new IllegalStateException("close failed");
            }
        });
        p.nextToken();
        assertThrows(IllegalStateException.class, p::close);
        assertEquals(1, pool.pooledCount());
    }
}
