package cn.edu.nuist.canteen.order;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;

import cn.edu.nuist.canteen.CanteenApplication;
import cn.edu.nuist.canteen.order.Orders.RequestedLine;
import cn.edu.nuist.canteen.order.Orders.Submission;

import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.web.server.ResponseStatusException;

class OrderStockMySqlIT {

    @Test
    void onlyOneOfTwoDinersCanBuyTheLastPortion() throws Exception {
        try (var application = new SpringApplicationBuilder(CanteenApplication.class).run(
                "--server.port=0",
                "--spring.datasource.url=" + requiredEnv("CANTEEN_TEST_DB_URL"),
                "--spring.datasource.username=" + requiredEnv("CANTEEN_TEST_DB_USERNAME"),
                "--spring.datasource.password=" + System.getenv().getOrDefault("CANTEEN_TEST_DB_PASSWORD", ""),
                "--canteen.demo.enabled=false",
                "--canteen.redis.enabled=false")) {
            var jdbc = application.getBean(JdbcClient.class);
            var orders = application.getBean(OrderService.class);
            application.getBean(SqlSessionFactory.class).getConfiguration().addInterceptor(new ConcurrentDishReads());

            var prefix = "stock-it-" + UUID.randomUUID();
            var price = new BigDecimal("12.00");
            long canteen = insert(jdbc, "INSERT INTO canteens (name) VALUES (?)", prefix);
            long stall = insert(jdbc, "INSERT INTO stalls (canteen_id, name) VALUES (?, ?)", canteen, prefix);
            long dish = insert(jdbc, """
                    INSERT INTO dishes (stall_id, name, price, sale_status, stock)
                    VALUES (?, ?, ?, 'AVAILABLE', 1)
                    """, stall, "Last portion", price);
            long firstDiner = insertDiner(jdbc, prefix + "-first");
            long secondDiner = insertDiner(jdbc, prefix + "-second");
            var line = new RequestedLine(dish, 1, price);

            var workers = Executors.newFixedThreadPool(2);
            try {
                var first = workers.submit(() -> submit(orders, firstDiner, stall, line));
                var second = workers.submit(() -> submit(orders, secondDiner, stall, line));
                assertNotEquals(first.get(30, SECONDS), second.get(30, SECONDS),
                        "One submission must succeed and the other must report a conflict");
            } finally {
                workers.shutdownNow();
            }

            assertEquals(0, jdbc.sql("SELECT stock FROM dishes WHERE id = ?").param(dish)
                    .query(Integer.class).single());
            assertEquals(1L, jdbc.sql("SELECT COUNT(*) FROM meal_orders WHERE stall_id = ?").param(stall)
                    .query(Long.class).single());
            assertEquals(1L, jdbc.sql("""
                    SELECT COUNT(*) FROM order_items
                    WHERE dish_id = ? AND quantity = 1 AND stock_reserved = TRUE
                    """).param(dish).query(Long.class).single());
        }
    }

    private static boolean submit(OrderService orders, long diner, long stall, RequestedLine line) {
        var request = new Submission(stall, UUID.randomUUID(), List.of(line));
        try {
            orders.submit(diner, request);
            return true;
        } catch (ResponseStatusException conflict) {
            assertEquals(HttpStatus.CONFLICT, conflict.getStatusCode());
            return false;
        }
    }

    private static long insertDiner(JdbcClient jdbc, String username) {
        return insert(jdbc, """
                INSERT INTO accounts (username, password_hash, role) VALUES (?, 'unused', 'DINER')
                """, username);
    }

    private static long insert(JdbcClient jdbc, String sql, Object... parameters) {
        var key = new GeneratedKeyHolder();
        jdbc.sql(sql).params(parameters).update(key, "id");
        return key.getKey().longValue();
    }

    private static String requiredEnv(String name) {
        var value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Set " + name + " for a disposable MySQL test database");
        }
        return value;
    }

    @Intercepts(@Signature(type = Executor.class, method = "query",
            args = {MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class}))
    private static final class ConcurrentDishReads implements Interceptor {
        private final CyclicBarrier beforeDishRead = new CyclicBarrier(2);

        @Override
        public Object intercept(Invocation invocation) throws Throwable {
            var statement = (MappedStatement) invocation.getArgs()[0];
            if (statement.getId().equals(OrderMapper.class.getName() + ".lockAvailableDishes")) {
                // Both transactions must reach the inventory read before either can lock the dish row.
                beforeDishRead.await(15, SECONDS);
            }
            return invocation.proceed();
        }
    }
}
