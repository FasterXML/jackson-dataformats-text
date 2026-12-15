package tools.jackson.dataformat.yaml.deser;

import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.util.BufferRecycler;
import tools.jackson.core.util.RecyclerPool;
import tools.jackson.dataformat.yaml.*;

import static org.junit.jupiter.api.Assertions.assertEquals;

// Each parser must give back every BufferRecycler it takes from the pool
public class ParserRecyclerReleaseTest extends ModuleTestBase
{
    @SuppressWarnings("serial")
    static class CountingPool implements RecyclerPool<BufferRecycler>
    {
        final AtomicInteger acquired = new AtomicInteger();
        final AtomicInteger released = new AtomicInteger();

        @Override
        public BufferRecycler acquirePooled() {
            acquired.incrementAndGet();
            return new BufferRecycler();
        }

        @Override
        public void releasePooled(BufferRecycler r) {
            released.incrementAndGet();
        }
    }

    @Test
    public void testYAMLFactoryReleasesAllRecyclers() throws Exception
    {
        CountingPool pool = new CountingPool();
        YAMLMapper mapper = mapperBuilder(YAMLFactory.builder().recyclerPool(pool).build()).build();
        _readAll(mapper, pool);
    }

    @Test
    public void testAnchorReplayingFactoryReleasesAllRecyclers() throws Exception
    {
        CountingPool pool = new CountingPool();
        YAMLMapper mapper = mapperBuilder(YAMLAnchorReplayingFactory.builder().recyclerPool(pool).build()).build();
        _readAll(mapper, pool);
    }

    private void _readAll(YAMLMapper mapper, CountingPool pool) throws Exception
    {
        final String doc = "k: v\n";
        mapper.readValue(doc, Map.class);
        try (JsonParser p = mapper.createParser(doc.toCharArray())) {
            while (p.nextToken() != null) { }
        }
        mapper.readValue(doc.getBytes("UTF-8"), Map.class);
        mapper.readValue(new ByteArrayInputStream(doc.getBytes("UTF-8")), Map.class);
        mapper.readValue(new StringReader(doc), Map.class);
        // one BufferRecycler per parser, and each one given back
        assertEquals(5, pool.acquired.get(), "BufferRecyclers taken from the pool");
        assertEquals(5, pool.released.get(), "BufferRecyclers given back to the pool");
    }
}
