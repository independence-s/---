package cn.edu.nuist.canteen.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.*;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import cn.edu.nuist.canteen.order.WaitingDinersChanged;
import org.junit.jupiter.api.Test;
import redis.clients.jedis.Pipeline;
import redis.clients.jedis.RedisClient;
import redis.clients.jedis.exceptions.JedisConnectionException;
import redis.clients.jedis.params.SetParams;
import redis.clients.jedis.util.Pool;

class WaitingDinersCacheTest {
    private final CatalogMapper catalog = mock(CatalogMapper.class);
    private final RedisClient redis = mock(RedisClient.class);
    private final WaitingDinersCache cache = new WaitingDinersCache(redis, catalog, "test");
    private static final String KEY = "test:waiting:v2:";

    @Test
    void missingShopsDoNotCreateCacheEntries() {
        var queries = new StallQueries(catalog, Optional.of(cache));
        assertNull(queries.forMenu(91L));
        assertEquals(List.of(), queries.forCanteen(91L));
        verifyNoInteractions(redis);
    }

    @Test
    void batchesOnlyMissingCountsAndCachesZero() {
        when(redis.mget(KEY + 1, KEY + 2, KEY + 3)).thenReturn(Arrays.asList("8", null, null));
        when(catalog.countWaitingDiners(List.of(2L, 3L))).thenReturn(List.of(new Catalog.WaitingCount(3L, 4L)));
        var pipeline = mock(Pipeline.class);
        when(redis.pipelined()).thenReturn(pipeline);
        assertEquals(Map.of(1L, 8L, 2L, 0L, 3L, 4L), cache.counts(List.of(1L, 2L, 3L)));
        verify(catalog).countWaitingDiners(List.of(2L, 3L));
        verify(pipeline).set(KEY + 2, "0", SetParams.setParams().ex(5));
        verify(pipeline).set(KEY + 3, "4", SetParams.setParams().ex(5));
        verify(pipeline).sync();
    }

    @Test
    void cacheHitOnlyReplacesTheCount() {
        when(catalog.findStallInfo(1)).thenReturn(new Catalog.StallInfo(1, 2, "中苑", 1, "面馆", false));
        when(redis.mget(KEY + 1)).thenReturn(List.of("5"));
        var stall = new StallQueries(catalog, Optional.of(cache)).forMenu(1);
        assertEquals(new Catalog.Stall(1, 2, "中苑", 1, "面馆", false, 5), stall);
        verify(catalog, never()).countWaitingDiners(anyList());
    }

    @Test
    void connectionFailureFallsBackAndSkipsFurtherCalls() {
        when(redis.getPool()).thenReturn(mock(Pool.class));
        when(redis.mget(KEY + 1)).thenThrow(new JedisConnectionException("offline"));
        when(catalog.countWaitingDiners(List.of(1L))).thenReturn(List.of(new Catalog.WaitingCount(1, 3)));
        assertEquals(Map.of(1L, 3L), cache.counts(List.of(1L)));
        assertEquals(Map.of(1L, 3L), cache.counts(List.of(1L)));
        verify(redis).mget(KEY + 1);
        verify(redis.getPool()).clear();
        verify(catalog, times(2)).countWaitingDiners(List.of(1L));
    }

    @Test
    void evictionFailureDoesNotFailCompletedOrders() {
        when(redis.getPool()).thenReturn(mock(Pool.class));
        doThrow(new JedisConnectionException("offline")).when(redis).del(KEY + 42);
        cache.invalidate(new WaitingDinersChanged(42));
        verify(redis).del(KEY + 42);
    }
}
