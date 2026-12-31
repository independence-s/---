package cn.edu.nuist.canteen.catalog;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import cn.edu.nuist.canteen.order.WaitingDinersChanged;
import org.apache.commons.pool2.impl.GenericObjectPoolConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import redis.clients.jedis.Connection;
import redis.clients.jedis.DefaultJedisClientConfig;
import redis.clients.jedis.RedisClient;
import redis.clients.jedis.exceptions.JedisConnectionException;
import redis.clients.jedis.exceptions.JedisException;
import redis.clients.jedis.params.SetParams;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "canteen.redis.enabled", havingValue = "true")
class WaitingDinersRedisConfiguration {
    @Bean(destroyMethod = "close")
    RedisClient redisClient(@Value("${canteen.redis.host}") String host,
                            @Value("${canteen.redis.port}") int port,
                            @Value("${canteen.redis.password}") String password) {
        var config = DefaultJedisClientConfig.builder().timeoutMillis(200);
        if (!password.isEmpty()) config.password(password);
        var pool = new GenericObjectPoolConfig<Connection>();
        pool.setMaxWait(Duration.ofMillis(100));
        return RedisClient.builder().hostAndPort(host, port).clientConfig(config.build()).poolConfig(pool).build();
    }
}

@Component
@ConditionalOnProperty(name = "canteen.redis.enabled", havingValue = "true")
class WaitingDinersCache {
    private static final Logger log = LoggerFactory.getLogger(WaitingDinersCache.class);
    private static final int TTL_SECONDS = 5;
    private final AtomicLong retryAfter = new AtomicLong();
    private final RedisClient redis;
    private final CatalogMapper catalog;
    private final String prefix;

    WaitingDinersCache(RedisClient redis, CatalogMapper catalog, @Value("${canteen.redis.prefix}") String prefix) {
        this.redis = redis;
        this.catalog = catalog;
        this.prefix = prefix + ":waiting:v2:";
    }

    Map<Long, Long> counts(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        if (backingOff()) return load(catalog, ids);
        var result = new HashMap<Long, Long>();
        try {
            var values = redis.mget(ids.stream().map(id -> prefix + id).toArray(String[]::new));
            for (int i = 0; i < ids.size(); i++) {
                String value = values.get(i);
                if (value == null) continue;
                long count = Long.parseLong(value);
                if (count >= 0) result.put(ids.get(i), count);
            }
        } catch (JedisException | NumberFormatException ex) {
            backOff(ex);
            return load(catalog, ids);
        }
        var missing = ids.stream().filter(id -> !result.containsKey(id)).toList();
        if (missing.isEmpty()) return result;
        var fresh = load(catalog, missing);
        result.putAll(fresh);
        try (var pipeline = redis.pipelined()) {
            var expiry = SetParams.setParams().ex(TTL_SECONDS);
            fresh.forEach((id, count) -> pipeline.set(prefix + id, count.toString(), expiry));
            pipeline.sync();
        } catch (JedisException ex) {
            backOff(ex);
        }
        return result;
    }

    static Map<Long, Long> load(CatalogMapper catalog, List<Long> ids) {
        var counts = new HashMap<Long, Long>();
        ids.forEach(id -> counts.put(id, 0L));
        catalog.countWaitingDiners(ids).forEach(row -> counts.put(row.stallId(), row.diners()));
        return counts;
    }

    @TransactionalEventListener
    void invalidate(WaitingDinersChanged change) {
        if (backingOff()) return;
        try {
            redis.del(prefix + change.stallId());
        } catch (JedisException ex) {
            backOff(ex);
        }
    }

    private boolean backingOff() {
        return System.currentTimeMillis() < retryAfter.get();
    }

    private void backOff(RuntimeException ex) {
        long now = System.currentTimeMillis();
        if (retryAfter.getAndSet(now + TTL_SECONDS * 1000L) <= now) {
            // A Redis restart invalidates all idle sockets. Do not retry them one by one.
            if (ex instanceof JedisConnectionException) {
                redis.getPool().clear();
            }
            log.warn("Waiting count cache unavailable, querying MySQL for {} seconds ({})",
                    TTL_SECONDS, ex.getClass().getSimpleName());
        }
    }
}
