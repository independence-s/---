package cn.edu.nuist.canteen.order;

import static cn.edu.nuist.canteen.MySqlTestSupport.insert;
import static cn.edu.nuist.canteen.MySqlTestSupport.startApplication;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;

import cn.edu.nuist.canteen.catalog.BusinessDay;
import cn.edu.nuist.canteen.order.Orders.PaymentMethod;
import cn.edu.nuist.canteen.order.Orders.PickupConfirmation;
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
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.security.crypto.password.PasswordEncoder;

import tools.jackson.databind.ObjectMapper;

class OrderStockMySqlIT {

    private static final String PREP = "/api/staff/daily-prep";

    @Test
    void orderEventsReachOnlyTheOrderOwnerAndItsStallAfterCommit() throws Exception {
        try (var application = startApplication()) {
            var jdbc = application.getBean(JdbcClient.class);
            var orders = application.getBean(OrderService.class);
            var json = application.getBean(ObjectMapper.class);
            int port = application.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
            var base = URI.create("http://127.0.0.1:" + port);
            var dish = insertDish(jdbc, 2);
            var anotherDish = insertDish(jdbc, 2);
            var password = "OrderStreamTest26!";
            var hash = application.getBean(PasswordEncoder.class).encode(password);
            var dinerName = "stream-diner-" + UUID.randomUUID();
            long dinerId = insert(jdbc, "INSERT INTO accounts (username, password_hash, role) VALUES (?, ?, 'DINER')",
                    dinerName, hash);
            var otherDinerName = "stream-other-diner-" + UUID.randomUUID();
            insert(jdbc, "INSERT INTO accounts (username, password_hash, role) VALUES (?, ?, 'DINER')", otherDinerName, hash);
            var staffName = "stream-staff-" + UUID.randomUUID();
            long staffId = insert(jdbc, "INSERT INTO accounts (username, password_hash, role, stall_id) VALUES (?, ?, 'STAFF', ?)",
                    staffName, hash, dish.stallId());
            var otherStaffName = "stream-other-staff-" + UUID.randomUUID();
            insert(jdbc, "INSERT INTO accounts (username, password_hash, role, stall_id) VALUES (?, ?, 'STAFF', ?)",
                    otherStaffName, hash, anotherDish.stallId());
            var diner = new StaffSession(base, json);
            var staff = new StaffSession(base, json);
            var otherDiner = new StaffSession(base, json);
            var otherStaff = new StaffSession(base, json);
            assertEquals(401, diner.get("/api/orders/events").statusCode());
            diner.login(dinerName, password);
            staff.login(staffName, password);
            otherDiner.login(otherDinerName, password);
            otherStaff.login(otherStaffName, password);
            assertEquals(403, diner.get("/api/staff/orders/events").statusCode());
            assertEquals(403, staff.get("/api/orders/events").statusCode());

            try (var dinerStream = diner.events("/api/orders/events");
                 var staffStream = staff.events("/api/staff/orders/events");
                 var otherDinerStream = otherDiner.events("/api/orders/events");
                 var otherStaffStream = otherStaff.events("/api/staff/orders/events")) {
                var created = orders.submit(dinerId, new Submission(dish.stallId(), UUID.randomUUID(), List.of(dish.line())));
                long id = created.order().id();
                assertEquals("orders-changed", dinerStream.next(5));
                assertEquals("orders-changed", staffStream.next(5));
                assertEquals("PREPARING", json.readTree(diner.get("/api/orders/" + id).body()).get("order").get("status").asText());

                orders.markReady(id, staffId, dish.stallId());
                assertEquals("orders-changed", dinerStream.next(5));
                assertEquals("orders-changed", staffStream.next(5));
                assertEquals("READY", json.readTree(diner.get("/api/orders/" + id).body()).get("order").get("status").asText());
                assertNull(otherDinerStream.next(1));
                assertNull(otherStaffStream.next(1));
            }
        }
    }

    @Test
    void waitingCountIncludesReadyOrdersUntilTheDinersLastPickup() throws Exception {
        try (var application = startApplication()) {
            var jdbc = application.getBean(JdbcClient.class);
            var orders = application.getBean(OrderService.class);
            var json = application.getBean(ObjectMapper.class);
            var dish = insertDish(jdbc, 2);
            long stall = dish.stallId();
            long diner = insertDiner(jdbc);
            long staff = insert(jdbc, "INSERT INTO accounts (username, password_hash, role, stall_id) VALUES (?, ?, 'STAFF', ?)",
                    "waiting-staff-" + UUID.randomUUID(), "unused", stall);
            int port = application.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
            var catalog = new StaffSession(URI.create("http://127.0.0.1:" + port), json);
            assertEquals(0, catalog.waitingDiners(stall));

            var first = orders.submit(diner, new Submission(stall, UUID.randomUUID(), List.of(dish.line()))).order();
            assertEquals(1, catalog.waitingDiners(stall));
            var second = orders.submit(diner, new Submission(stall, UUID.randomUUID(), List.of(dish.line()))).order();
            orders.markReady(first.id(), staff, stall);
            orders.markReady(second.id(), staff, stall);
            assertEquals(1, catalog.waitingDiners(stall));

            orders.confirmPickup(first.id(), stall, staff,
                    new PickupConfirmation(null, first.pickupBizDate(), first.pickupNumber(), true));
            assertEquals(1, catalog.waitingDiners(stall));
            orders.confirmPickup(second.id(), stall, staff,
                    new PickupConfirmation(null, second.pickupBizDate(), second.pickupNumber(), true));
            assertEquals(0, catalog.waitingDiners(stall));
        }
    }

    @Test
    void onlyOneOfTwoDinersCanBuyTheLastPortion() throws Exception {
        try (var application = startApplication()) {
            var jdbc = application.getBean(JdbcClient.class);
            var orders = application.getBean(OrderService.class);
            synchronizeBeforeQuery(application, "lockAvailableDishes");

            var dish = insertDish(jdbc, 1);
            insertStaff(jdbc, dish.stallId());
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
            insertStaff(jdbc, dish.stallId());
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
            assertEquals(1, results.first().order().pickupNumber());
            assertEquals(1, jdbc.sql("SELECT last_number FROM stall_pickup_sequences WHERE stall_id = ?")
                    .param(dish.stallId()).query(Integer.class).single());
            assertSingleReservation(jdbc, dish, 1);
        }
    }

    @Test
    void pickupNumbersAreScopedToStallAndDayAndRequireOrderPageVerification() throws Exception {
        try (var application = startApplication()) {
            var jdbc = application.getBean(JdbcClient.class);
            var orders = application.getBean(OrderService.class);
            var json = application.getBean(ObjectMapper.class);
            var today = BusinessDay.today();
            var yesterday = today.minusDays(1);
            var dish = insertDish(jdbc, 8);
            long stall = dish.stallId();
            var otherDish = insertDish(jdbc, 8);
            insertStaff(jdbc, stall);
            insertStaff(jdbc, otherDish.stallId());
            jdbc.sql("UPDATE daily_menu_stock SET planned_stock = NULL, remaining_stock = NULL WHERE dish_id = ?")
                    .param(dish.line().dishId()).update();
            jdbc.sql("INSERT INTO stall_pickup_sequences (stall_id, biz_date, last_number) VALUES (?, ?, 9)")
                    .params(stall, yesterday).update();
            long firstDiner = insertDiner(jdbc);
            long secondDiner = insertDiner(jdbc);
            long yesterdayOrder = insert(jdbc, """
                    INSERT INTO meal_orders (diner_id, stall_id, request_id, status, total,
                                             pickup_biz_date, pickup_number)
                    VALUES (?, ?, ?, 'READY', 12.00, ?, 1)
                    """, firstDiner, stall, UUID.randomUUID().toString(), yesterday);
            synchronizeBeforeQuery(application, "lockAvailableDishes");
            var first = new Submission(stall, UUID.randomUUID(), List.of(dish.line()));
            var second = new Submission(stall, UUID.randomUUID(), List.of(dish.line()));
            var results = runConcurrently(() -> orders.submit(firstDiner, first), () -> orders.submit(secondDiner, second));
            assertEquals(Set.of(1, 2), Set.of(results.first().order().pickupNumber(), results.second().order().pickupNumber()));
            var numbered = results.first().order().pickupNumber() == 1 ? results.first().order() : results.second().order();
            assertEquals(today, numbered.pickupBizDate());
            assertEquals(Orders.Status.PREPARING, numbered.status());
            var otherOrder = orders.submit(firstDiner,
                    new Submission(otherDish.stallId(), UUID.randomUUID(), List.of(otherDish.line())));
            assertEquals(1, otherOrder.order().pickupNumber());

            String staffName = "pickup-it-" + UUID.randomUUID();
            String password = "DailyPickupTest26!";
            long staff = insert(jdbc, "INSERT INTO accounts (username, password_hash, role, stall_id) VALUES (?, ?, 'STAFF', ?)",
                    staffName, application.getBean(PasswordEncoder.class).encode(password), stall);
            int port = application.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
            var session = new StaffSession(URI.create("http://127.0.0.1:" + port), json);
            assertEquals(204, session.post("/api/auth/login", "application/x-www-form-urlencoded",
                    "username=" + staffName + "&password=" + password).statusCode());
            String lookup = "/api/staff/pickup-numbers/1";
            assertEquals(404, session.get(lookup).statusCode(), "An earlier day's ready order is separate from today's lookup");
            assertEquals(1, orders.markReady(numbered.id(), staff, stall).pickupNumber());
            assertEquals(numbered.id(), json.readTree(session.get(lookup).body()).get("order").get("id").asLong());

            String confirmPath = "/api/staff/orders/" + numbered.id() + "/confirm-pickup";
            var verification = json.createObjectNode().put("pickupNumber", 1).put("pickupBizDate", today.toString());
            assertEquals(400, session.post(confirmPath, "application/json", json.writeValueAsString(verification)).statusCode());
            verification.put("orderPageChecked", true).put("pickupBizDate", yesterday.toString());
            assertEquals(409, session.post(confirmPath, "application/json", json.writeValueAsString(verification)).statusCode());
            verification.put("pickupBizDate", today.toString());
            var handled = session.post(confirmPath, "application/json", json.writeValueAsString(verification));
            assertEquals(200, handled.statusCode());
            var completed = json.readTree(handled.body());
            assertEquals("COMPLETED", completed.get("status").asText());
            assertEquals(1, completed.get("pickupNumber").asInt());
            assertEquals(409, session.post(confirmPath, "application/json", json.writeValueAsString(verification)).statusCode());
            assertEquals(Orders.Status.READY, orders.stallOrder(yesterdayOrder, stall).order().status());

            long pendingOrder = insert(jdbc, """
                    INSERT INTO meal_orders (diner_id, stall_id, request_id, status, total)
                    VALUES (?, ?, ?, 'PENDING', 12.00)
                    """, firstDiner, stall, UUID.randomUUID().toString());
            var legacyReady = orders.markReady(pendingOrder, staff, stall);
            assertEquals(Orders.Status.READY, legacyReady.status());
            assertEquals(3, legacyReady.pickupNumber());
        }
    }

    @Test
    void dailyPreparationKeepsSoldStockAndReturnsCancelledOrVoidedPortionsToTheirOriginalDay() throws Exception {
        try (var application = startApplication()) {
            var jdbc = application.getBean(JdbcClient.class);
            var orders = application.getBean(OrderService.class);
            var json = application.getBean(ObjectMapper.class);
            var price = new BigDecimal("12.00");
            var today = BusinessDay.today();
            var yesterday = today.minusDays(1);
            var name = "daily-it-" + UUID.randomUUID();
            long canteen = insert(jdbc, "INSERT INTO canteens (name) VALUES (?)", name);
            long stall = insert(jdbc, "INSERT INTO stalls (canteen_id, name) VALUES (?, ?)", canteen, name);
            long otherStall = insert(jdbc, "INSERT INTO stalls (canteen_id, name) VALUES (?, ?)", canteen, name + "-other");
            long noodles = insertTemplate(jdbc, stall, "Noodles", price, 5);
            long rice = insertTemplate(jdbc, stall, "Rice", price, 2);
            long soup = insertTemplate(jdbc, stall, "Soup", price, 1);
            long foreignDish = insertTemplate(jdbc, otherStall, "Foreign dish", price, 3);
            long oldStock = insert(jdbc, """
                    INSERT INTO daily_menu_stock (dish_id, biz_date, sale_price, planned_stock, remaining_stock)
                    VALUES (?, ?, ?, 10, 7)
                    """, noodles, yesterday, price);
            long diner = insertDiner(jdbc);
            long yesterdayOrder = insert(jdbc, """
                    INSERT INTO meal_orders (diner_id, stall_id, request_id, status, total)
                    VALUES (?, ?, ?, 'PENDING', 36.00)
                    """, diner, stall, UUID.randomUUID().toString());
            jdbc.sql("""
                    INSERT INTO order_items (order_id, dish_id, dish_name, unit_price, quantity, stock_reserved, daily_stock_id)
                    VALUES (?, ?, 'Noodles', ?, 3, TRUE, ?)
                    """).params(yesterdayOrder, noodles, price, oldStock).update();

            String password = "DailyPrepTest26!";
            String hash = application.getBean(PasswordEncoder.class).encode(password);
            long staff = insert(jdbc, "INSERT INTO accounts (username, password_hash, role, stall_id) VALUES (?, ?, 'STAFF', ?)",
                    name, hash, stall);
            int port = application.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
            var session = new StaffSession(URI.create("http://127.0.0.1:" + port), json);
            assertEquals(204, session.post("/api/auth/login", "application/x-www-form-urlencoded",
                    "username=" + name + "&password=" + password).statusCode());

            var draft = json.readTree(session.get(PREP).body());
            assertEquals(today.toString(), draft.get("bizDate").asText());
            assertEquals(3, draft.get("items").size());
            var noodlesDraft = draft.get("items").get(0);
            assertEquals(noodles, noodlesDraft.get("dishId").asLong());
            assertEquals(10, noodlesDraft.get("yesterdayPlannedStock").asInt());
            assertEquals(5, noodlesDraft.get("defaultStock").asInt());
            assertEquals(0, json.readTree(session.get("/api/catalog/stalls/" + stall + "/menu").body()).get("dishes").size());
            assertEquals(409, session.confirm(yesterday, noodles, rice).statusCode());
            assertEquals(409, session.confirm(today, noodles, foreignDish).statusCode());
            assertEquals(200, session.confirm(today, noodles, rice).statusCode());

            var menu = json.readTree(session.get("/api/catalog/stalls/" + stall + "/menu").body()).get("dishes");
            assertEquals(2, menu.size());
            assertEquals(8, menu.get(0).get("stock").asInt());
            assertEquals(true, menu.get(1).get("stock").isNull());
            assertThrows(ResponseStatusException.class, () -> orders.submit(diner,
                    new Submission(stall, UUID.randomUUID(), List.of(new RequestedLine(soup, 1, price)))));

            jdbc.sql("UPDATE dishes SET price = 14.00 WHERE id = ?").param(noodles).update();
            var order = orders.submit(diner, new Submission(stall, UUID.randomUUID(),
                    List.of(new RequestedLine(noodles, 3, price), new RequestedLine(rice, 1, price))));
            assertEquals(new BigDecimal("48.00"), order.order().total());
            long todayStock = order.items().getFirst().dailyStockId();
            assertNotEquals(oldStock, todayStock);
            assertEquals(5, remaining(jdbc, todayStock));
            assertEquals(200, session.confirm(today, noodles, rice).statusCode());
            assertEquals(5, remaining(jdbc, todayStock));
            assertEquals(8, jdbc.sql("SELECT planned_stock FROM daily_menu_stock WHERE id = ?")
                    .param(todayStock).query(Integer.class).single());

            orders.cancel(yesterdayOrder, diner);
            assertEquals(10, remaining(jdbc, oldStock));
            assertEquals(5, remaining(jdbc, todayStock));
            assertEquals(200, session.post(PREP + "/" + todayStock + "/restock", "application/json",
                    "{\"bizDate\":\"" + today + "\",\"quantity\":2}").statusCode());
            assertEquals(7, remaining(jdbc, todayStock));
            assertEquals(10, jdbc.sql("SELECT planned_stock FROM daily_menu_stock WHERE id = ?")
                    .param(todayStock).query(Integer.class).single());
            var cancelPreparing = assertThrows(ResponseStatusException.class, () -> orders.cancel(order.order().id(), diner));
            assertEquals(HttpStatus.CONFLICT, cancelPreparing.getStatusCode());
            assertEquals(7, remaining(jdbc, todayStock));
            assertEquals(Orders.Status.VOIDED, orders.voidOrder(order.order().id(), staff, stall, "设备故障").status());
            assertEquals(10, remaining(jdbc, todayStock));

            long riceStock = order.items().getLast().dailyStockId();
            String remainingPath = PREP + "/" + riceStock + "/remaining-stock";
            var setOne = json.createObjectNode().put("bizDate", today.toString()).put("quantity", 1).putNull("previousQuantity");
            assertEquals(200, session.write("PUT", remainingPath, "application/json", json.writeValueAsString(setOne)).statusCode());
            var lastPortion = orders.submit(diner, new Submission(stall, UUID.randomUUID(), List.of(new RequestedLine(rice, 1, price))));
            assertEquals(0, remaining(jdbc, riceStock));
            var ready = orders.markReady(lastPortion.order().id(), staff, stall);
            orders.confirmPickup(ready.id(), stall, staff, new PickupConfirmation(null, ready.pickupBizDate(), ready.pickupNumber(), true));

            setOne.put("previousQuantity", 1);
            assertEquals(409, session.write("PUT", remainingPath, "application/json", json.writeValueAsString(setOne)).statusCode());
            var soldOut = json.readTree(session.get("/api/catalog/stalls/" + stall + "/menu").body()).get("dishes").get(1);
            assertEquals("SOLD_OUT", soldOut.get("saleStatus").asText());
            assertEquals(0, soldOut.get("stock").asInt());
            var duplicatePurchase = assertThrows(ResponseStatusException.class, () -> orders.submit(diner,
                    new Submission(stall, UUID.randomUUID(), List.of(new RequestedLine(rice, 1, price)))));
            assertEquals(HttpStatus.CONFLICT, duplicatePurchase.getStatusCode());
        }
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
        long dish = insertTemplate(jdbc, stall, "Test dish", price, stock);
        insert(jdbc, """
                INSERT INTO daily_menu_stock (dish_id, biz_date, sale_price, planned_stock, remaining_stock)
                VALUES (?, ?, ?, ?, ?)
                """, dish, BusinessDay.today(), price, stock, stock);
        return new DishFixture(stall, new RequestedLine(dish, 1, price));
    }

    private static long insertTemplate(JdbcClient jdbc, long stall, String name, BigDecimal price, int stock) {
        return insert(jdbc, """
                INSERT INTO dishes (stall_id, name, price, sale_status, default_stock)
                VALUES (?, ?, ?, 'AVAILABLE', ?)
                """, stall, name, price, stock);
    }

    private static int remaining(JdbcClient jdbc, long stockId) {
        return jdbc.sql("SELECT remaining_stock FROM daily_menu_stock WHERE id = ?").param(stockId)
                .query(Integer.class).single();
    }

    private static void insertStaff(JdbcClient jdbc, long stallId) {
        insert(jdbc, "INSERT INTO accounts (username, password_hash, role, stall_id) VALUES (?, ?, 'STAFF', ?)",
                "stock-staff-" + UUID.randomUUID(), "unused", stallId);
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
        assertEquals(remainingStock, jdbc.sql("SELECT remaining_stock FROM daily_menu_stock WHERE dish_id = ?")
                .param(dishId)
                .query(Integer.class).single());
        assertEquals(1L, jdbc.sql("SELECT COUNT(*) FROM meal_orders WHERE stall_id = ?").param(dish.stallId())
                .query(Long.class).single());
        assertEquals(1L, jdbc.sql("""
                SELECT COUNT(*) FROM order_items i JOIN daily_menu_stock s ON s.id = i.daily_stock_id
                WHERE i.dish_id = ? AND i.quantity = 1 AND i.stock_reserved = TRUE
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

    private record DishFixture(long stallId, RequestedLine line) {
    }

    private record ConcurrentResults<T>(T first, T second) {
    }

    private record EventStream(InputStream body, LinkedBlockingQueue<String> notifications) implements AutoCloseable {
        private EventStream(InputStream body) {
            this(body, new LinkedBlockingQueue<>());
            Thread.startVirtualThread(() -> {
                try (var reader = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (line.startsWith("event:")) notifications.add(line.substring(6).strip());
                    }
                } catch (IOException disconnected) {
                    // Closing the response can interrupt the background reader.
                }
            });
        }

        String next(long seconds) throws InterruptedException {
            return notifications.poll(seconds, SECONDS);
        }

        @Override
        public void close() throws IOException {
            body.close();
        }
    }

    private static final class StaffSession {
        private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();
        private final URI base;
        private final ObjectMapper json;

        private StaffSession(URI base, ObjectMapper json) {
            this.base = base;
            this.json = json;
        }

        private HttpResponse<String> get(String path) throws Exception {
            return client.send(request(path).GET().build(), HttpResponse.BodyHandlers.ofString());
        }

        private int waitingDiners(long stallId) throws Exception {
            var response = get("/api/catalog/stalls/" + stallId + "/menu");
            assertEquals(200, response.statusCode());
            return json.readTree(response.body()).get("stall").get("waitingDiners").asInt();
        }

        private void login(String username, String password) throws Exception {
            assertEquals(204, post("/api/auth/login", "application/x-www-form-urlencoded",
                    "username=" + username + "&password=" + password).statusCode());
        }

        private EventStream events(String path) throws Exception {
            var response = client.send(request(path).header("Accept", "text/event-stream").GET().build(),
                    HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) {
                response.body().close();
                throw new AssertionError("Expected event stream for " + path + ", got " + response.statusCode());
            }
            return new EventStream(response.body());
        }

        private HttpResponse<String> confirm(LocalDate date, long limitedDish, long unlimitedDish) throws Exception {
            var body = json.createObjectNode().put("bizDate", date.toString());
            var items = body.putArray("items");
            items.addObject().put("dishId", limitedDish).put("plannedStock", 8);
            items.addObject().put("dishId", unlimitedDish).putNull("plannedStock");
            return post(PREP, "application/json", json.writeValueAsString(body));
        }

        private HttpResponse<String> post(String path, String type, String body) throws Exception {
            return write("POST", path, type, body);
        }

        private HttpResponse<String> write(String method, String path, String type, String body) throws Exception {
            var token = json.readTree(get("/api/auth/csrf").body());
            var request = request(path).header("Content-Type", type)
                    .header(token.get("headerName").asText(), token.get("token").asText())
                    .method(method, HttpRequest.BodyPublishers.ofString(body)).build();
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }

        private HttpRequest.Builder request(String path) {
            return HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(15));
        }
    }

    @Intercepts(@Signature(type = Executor.class, method = "query",
            args = {MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class}))
    private static final class ConcurrentReads implements Interceptor {
        private final String statementId;
        private final CyclicBarrier barrier = new CyclicBarrier(2);
        private final AtomicInteger remaining = new AtomicInteger(2);

        private ConcurrentReads(String statementId) {
            this.statementId = statementId;
        }

        @Override
        public Object intercept(Invocation invocation) throws Throwable {
            var statement = (MappedStatement) invocation.getArgs()[0];
            if (statementId.equals(statement.getId()) && remaining.getAndDecrement() > 0) {
                // Both transactions reach the locking query before either one acquires the row lock.
                barrier.await(15, SECONDS);
            }
            return invocation.proceed();
        }
    }
}
