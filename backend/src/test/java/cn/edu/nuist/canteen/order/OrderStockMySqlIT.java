package cn.edu.nuist.canteen.order;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;

import cn.edu.nuist.canteen.CanteenApplication;
import cn.edu.nuist.canteen.order.Orders.PaymentMethod;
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
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.web.server.ResponseStatusException;

class OrderStockMySqlIT {

    @Test
    void onlyOneOfTwoDinersCanBuyTheLastPortion() throws Exception {
        try (var application = startApplication()) {
            var jdbc = application.getBean(JdbcClient.class);
            var orders = application.getBean(OrderService.class);
            synchronizeBeforeQuery(application, "lockAvailableDishes");

            var dish = insertDish(jdbc, 1);
            long firstDiner = insertDiner(jdbc);
            long secondDiner = insertDiner(jdbc);
            var results = runConcurrently(
                    () -> submit(orders, firstDiner, dish.stallId(), dish.line()),
                    () -> submit(orders, secondDiner, dish.stallId(), dish.line()));

            assertNotEquals(results.first(), results.second(),
                    "One submission must succeed and the other must report a conflict");
            assertSingleReservation(jdbc, dish, 0);
        }
    }

    @Test
    void concurrentRetriesByTheSameDinerReuseTheOrderAndReserveStockOnce() throws Exception {
        try (var application = startApplication()) {
            var jdbc = application.getBean(JdbcClient.class);
            var orders = application.getBean(OrderService.class);
            synchronizeBeforeQuery(application, "lockDiner");

            var dish = insertDish(jdbc, 2);
            long diner = insertDiner(jdbc);
            var requestId = UUID.randomUUID();
            var request = new Submission(dish.stallId(), requestId, List.of(dish.line()), PaymentMethod.SIMULATED);
            var results = runConcurrently(() -> orders.submit(diner, request), () -> orders.submit(diner, request));

            assertEquals(results.first(), results.second(), "Both calls must return the same order detail");
            assertEquals(PaymentMethod.SIMULATED, results.first().order().paymentMethod());
            long persistedOrderId = jdbc.sql("""
                    SELECT id FROM meal_orders WHERE stall_id = ? AND diner_id = ? AND request_id = ?
                    """).params(dish.stallId(), diner, requestId.toString()).query(Long.class).single();
            assertEquals(persistedOrderId, results.first().order().id());
            assertSingleReservation(jdbc, dish, 1);
        }
    }

    private static ConfigurableApplicationContext startApplication() {
        return new SpringApplicationBuilder(CanteenApplication.class).run(
                "--server.port=0",
                "--spring.datasource.url=" + requiredEnv("CANTEEN_TEST_DB_URL"),
                "--spring.datasource.username=" + requiredEnv("CANTEEN_TEST_DB_USERNAME"),
                "--spring.datasource.password=" + System.getenv().getOrDefault("CANTEEN_TEST_DB_PASSWORD", ""),
                "--canteen.demo.enabled=false",
                "--canteen.redis.enabled=false");
    }

    private static void synchronizeBeforeQuery(ConfigurableApplicationContext application, String mapperMethod) {
        application.getBean(SqlSessionFactory.class).getConfiguration()
                .addInterceptor(new ConcurrentReads(OrderMapper.class.getName() + "." + mapperMethod));
    }

    private static DishFixture insertDish(JdbcClient jdbc, int stock) {
        var name = "stock-it-" + UUID.randomUUID();
        var price = new BigDecimal("12.00");
        long canteen = insert(jdbc, "INSERT INTO canteens (name) VALUES (?)", name);
        long stall = insert(jdbc, "INSERT INTO stalls (canteen_id, name) VALUES (?, ?)", canteen, name);
        long dish = insert(jdbc, """
                INSERT INTO dishes (stall_id, name, price, sale_status, stock)
                VALUES (?, ?, ?, 'AVAILABLE', ?)
                """, stall, "Test dish", price, stock);
        return new DishFixture(stall, new RequestedLine(dish, 1, price));
    }

    private static <T> ConcurrentResults<T> runConcurrently(Callable<T> firstCall, Callable<T> secondCall)
            throws Exception {
        var workers = Executors.newFixedThreadPool(2);
        try {
            var first = workers.submit(firstCall);
            var second = workers.submit(secondCall);
            return new ConcurrentResults<>(first.get(30, SECONDS), second.get(30, SECONDS));
        } finally {
            workers.shutdownNow();
        }
    }

    private static void assertSingleReservation(JdbcClient jdbc, DishFixture dish, int remainingStock) {
        long dishId = dish.line().dishId();
        assertEquals(remainingStock, jdbc.sql("SELECT stock FROM dishes WHERE id = ?").param(dishId)
                .query(Integer.class).single());
        assertEquals(1L, jdbc.sql("SELECT COUNT(*) FROM meal_orders WHERE stall_id = ?").param(dish.stallId())
                .query(Long.class).single());
        assertEquals(1L, jdbc.sql("""
                SELECT COUNT(*) FROM order_items
                WHERE dish_id = ? AND quantity = 1 AND stock_reserved = TRUE
                """).param(dishId).query(Long.class).single());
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

    private static long insertDiner(JdbcClient jdbc) {
        return insert(jdbc, """
                INSERT INTO accounts (username, password_hash, role) VALUES (?, 'unused', 'DINER')
                """, "stock-it-" + UUID.randomUUID());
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

    private record DishFixture(long stallId, RequestedLine line) {
    }

    private record ConcurrentResults<T>(T first, T second) {
    }

    @Intercepts(@Signature(type = Executor.class, method = "query",
            args = {MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class}))
    private static final class ConcurrentReads implements Interceptor {
        private final String statementId;
        private final CyclicBarrier barrier = new CyclicBarrier(2);

        private ConcurrentReads(String statementId) {
            this.statementId = statementId;
        }

        @Override
        public Object intercept(Invocation invocation) throws Throwable {
            var statement = (MappedStatement) invocation.getArgs()[0];
            if (statementId.equals(statement.getId())) {
                // Both transactions reach the locking query before either one acquires the row lock.
                barrier.await(15, SECONDS);
            }
            return invocation.proceed();
        }
    }
}
