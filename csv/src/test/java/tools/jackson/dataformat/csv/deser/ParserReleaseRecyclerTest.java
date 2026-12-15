package tools.jackson.dataformat.csv.deser;

import java.io.StringReader;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.util.BufferRecycler;
import tools.jackson.core.util.JsonRecyclerPools;
import tools.jackson.core.util.RecyclerPool;
import tools.jackson.dataformat.csv.*;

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
