package cn.edu.nuist.canteen.account;

import static cn.edu.nuist.canteen.MySqlTestSupport.insert;
import static cn.edu.nuist.canteen.MySqlTestSupport.startApplication;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;

import cn.edu.nuist.canteen.catalog.BusinessDay;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class AccountProfileMySqlIT {

    private static final String PASSWORD = "TestProfilePassword1";
    private static final String PROFILE_PATH = "/api/auth/profile";

    @Test
    void bothRolesCanSaveOnlyTheirOwnProfile() throws Exception {
        try (var application = startApplication()) {
            var jdbc = application.getBean(JdbcClient.class);
            var passwordHash = application.getBean(PasswordEncoder.class).encode(PASSWORD);
            var mapper = application.getBean(ObjectMapper.class);
            var base = URI.create("http://127.0.0.1:" + application.getEnvironment().getRequiredProperty("local.server.port"));
            long canteen = insert(jdbc, "INSERT INTO canteens (name) VALUES (?)", "Profile test");
            long stall = insert(jdbc, "INSERT INTO stalls (canteen_id, name) VALUES (?, ?)", canteen, "Profile test stall");
            String dinerName = "profile-diner-" + UUID.randomUUID();
            String staffName = "profile-staff-" + UUID.randomUUID();
            insert(jdbc, "INSERT INTO accounts (username, password_hash, role) VALUES (?, ?, 'DINER')", dinerName, passwordHash);
            insert(jdbc, "INSERT INTO accounts (username, password_hash, role, stall_id) VALUES (?, ?, 'STAFF', ?)",
                    staffName, passwordHash, stall);

            var diner = new Session(base, mapper);
            var staff = new Session(base, mapper);
            assertEquals(401, diner.get(PROFILE_PATH).statusCode());
            assertEquals(401, diner.putProfile("示例", null).statusCode());
            diner.login(dinerName);
            staff.login(staffName);
            assertTrue(diner.profile().get("displayName").isNull());

            assertEquals(200, diner.putProfile("  师生测试  ", "diner@example.test").statusCode());
            assertEquals("师生测试", diner.profile().get("displayName").asText());
            assertTrue(staff.profile().get("contactInfo").isNull());

            assertEquals(200, staff.putProfile("商家测试", "staff@example.test").statusCode());
            assertEquals(200, diner.putProfile("师生修改", null).statusCode());
            assertEquals(400, diner.putProfile("  ", null).statusCode());
            var dinerProfile = diner.profile();
            var staffProfile = staff.profile();
            assertEquals(dinerName, dinerProfile.get("username").asText());
            assertEquals("DINER", dinerProfile.get("role").asText());
            assertEquals("师生修改", dinerProfile.get("displayName").asText());
            assertTrue(dinerProfile.get("contactInfo").isNull());
            assertEquals(staffName, staffProfile.get("username").asText());
            assertEquals("STAFF", staffProfile.get("role").asText());
            assertEquals("商家测试", staffProfile.get("displayName").asText());
            assertEquals("staff@example.test", staffProfile.get("contactInfo").asText());
        }
    }

    @Test
    void campusAdministratorCanManageStoresAndRevokeAccountSessions() throws Exception {
        String administrator = "admin-it-" + UUID.randomUUID();
        try (var application = startApplication("--canteen.admin.username=" + administrator,
                "--canteen.admin.password=" + PASSWORD)) {
            var jdbc = application.getBean(JdbcClient.class);
            var mapper = application.getBean(ObjectMapper.class);
            var base = URI.create("http://127.0.0.1:" + application.getEnvironment().getRequiredProperty("local.server.port"));
            var admin = new Session(base, mapper);
            assertEquals(401, admin.get("/api/admin/catalog").statusCode());
            admin.login(administrator);
            assertEquals("ADMIN", admin.profile().get("role").asText());
            assertEquals(403, admin.get("/api/staff/orders").statusCode());

            String canteenName = "Campus test " + UUID.randomUUID();
            assertEquals(201, admin.json("POST", "/api/admin/catalog/canteens", mapper.createObjectNode().put("name", canteenName)).statusCode());
            var overview = mapper.readTree(admin.get("/api/admin/catalog").body());
            long canteen = find(overview.get("canteens"), "name", canteenName).get("id").asLong();
            var stallInput = mapper.createObjectNode().put("canteenId", canteen).put("name", "新店").put("floorNumber", 2);
            assertEquals(201, admin.json("POST", "/api/admin/catalog/stalls", stallInput).statusCode());
            var stalls = mapper.readTree(admin.get("/api/catalog/canteens/" + canteen + "/stalls").body());
            long stall = find(stalls, "name", "新店").get("id").asLong();
            stallInput.put("floorNumber", 3);
            assertEquals(204, admin.json("PUT", "/api/admin/catalog/stalls/" + stall, stallInput).statusCode());
            stalls = mapper.readTree(admin.get("/api/catalog/canteens/" + canteen + "/stalls").body());
            assertEquals(3, find(stalls, "name", "新店").get("floorNumber").asInt());

            String staffName = "admin-staff-" + UUID.randomUUID();
            var staffInput = mapper.createObjectNode().put("username", staffName).put("password", PASSWORD)
                    .put("role", "STAFF").put("stallId", stall);
            assertEquals(201, admin.json("POST", "/api/admin/accounts", staffInput).statusCode());
            assertEquals(409, admin.json("POST", "/api/admin/accounts", staffInput).statusCode());
            var invalid = mapper.createObjectNode().put("username", "admin-invalid").put("password", PASSWORD).put("role", "ADMIN");
            assertEquals(400, admin.json("POST", "/api/admin/accounts", invalid).statusCode());

            var staff = new Session(base, mapper);
            var dormant = new Session(base, mapper);
            staff.login(staffName);
            dormant.login(staffName);
            assertEquals(403, staff.get("/api/admin/accounts").statusCode());
            String canteenPath = "/api/admin/catalog/canteens/" + canteen;
            assertEquals(401, new Session(base, mapper).delete(canteenPath).statusCode());
            assertEquals(403, staff.delete(canteenPath).statusCode());
            assertEquals(409, admin.delete(canteenPath).statusCode());
            var menu = mapper.readTree(staff.get("/api/staff/stall").body());
            assertEquals(stall, menu.get("stall").get("id").asLong());
            var directory = mapper.readTree(admin.get("/api/admin/accounts").body());
            long staffId = find(directory, "username", staffName).get("id").asLong();
            String enabledPath = "/api/admin/accounts/" + staffId + "/enabled";
            var enabled = mapper.createObjectNode().put("enabled", false);
            assertEquals(204, admin.json("PATCH", enabledPath, enabled).statusCode());
            assertEquals(401, staff.get(PROFILE_PATH).statusCode());
            assertEquals(401, staff.loginStatus(staffName));
            enabled.put("enabled", true);
            assertEquals(204, admin.json("PATCH", enabledPath, enabled).statusCode());
            assertEquals(401, dormant.get(PROFILE_PATH).statusCode());
            staff.login(staffName);
            assertEquals("STAFF", staff.profile().get("role").asText());

            long destination = insert(jdbc, "INSERT INTO canteens (name) VALUES (?)", "Campus relocation test");
            stallInput.put("canteenId", destination);
            assertEquals(204, admin.json("PUT", "/api/admin/catalog/stalls/" + stall, stallInput).statusCode());
            assertEquals(204, admin.delete(canteenPath).statusCode());
            assertEquals(404, admin.delete(canteenPath).statusCode());
            var movedMenu = mapper.readTree(staff.get("/api/staff/stall").body());
            assertEquals(stall, movedMenu.get("stall").get("id").asLong());
            assertEquals(destination, movedMenu.get("stall").get("canteenId").asLong());

            String newUsername = "combined-staff-" + UUID.randomUUID();
            var combined = mapper.createObjectNode().put("username", newUsername).put("password", PASSWORD).put("role", "STAFF");
            var newStall = combined.putObject("newStall").put("canteenId", destination).put("name", "新档口").put("floorNumber", 4);
            assertEquals(201, admin.json("POST", "/api/admin/accounts", combined).statusCode());
            var newStaff = new Session(base, mapper);
            newStaff.login(newUsername);
            var registered = mapper.readTree(newStaff.get("/api/staff/stall").body()).get("stall");
            assertEquals("新档口", registered.get("name").asText());
            assertEquals(4, registered.get("floorNumber").asInt());

            newStall.put("name", "重复账号不应留下档口");
            assertEquals(409, admin.json("POST", "/api/admin/accounts", combined).statusCode());
            assertEquals(0, jdbc.sql("SELECT COUNT(*) FROM stalls WHERE canteen_id = ? AND name = ?")
                    .params(destination, "重复账号不应留下档口").query(Integer.class).single());
        }
    }

    @Test
    void ordersRequireAnEnabledStaffAccountAndAnOpenStall() throws Exception {
        String administrator = "availability-admin-" + UUID.randomUUID();
        try (var application = startApplication("--canteen.admin.username=" + administrator,
                "--canteen.admin.password=" + PASSWORD)) {
            var jdbc = application.getBean(JdbcClient.class);
            var hash = application.getBean(PasswordEncoder.class).encode(PASSWORD);
            var json = application.getBean(ObjectMapper.class);
            var base = URI.create("http://127.0.0.1:" + application.getEnvironment().getRequiredProperty("local.server.port"));
            String name = "availability-" + UUID.randomUUID();
            long canteen = insert(jdbc, "INSERT INTO canteens (name) VALUES (?)", name);
            long stall = insert(jdbc, "INSERT INTO stalls (canteen_id, name) VALUES (?, ?)", canteen, name);
            long dish = insert(jdbc, "INSERT INTO dishes (stall_id, name, price, sale_status) VALUES (?, '鸡腿饭', 12.50, 'AVAILABLE')", stall);
            insert(jdbc, """
                    INSERT INTO daily_menu_stock (dish_id, biz_date, sale_price, planned_stock, remaining_stock)
                    VALUES (?, ?, 12.50, 3, 3)
                    """, dish, BusinessDay.today());
            String dinerName = "availability-diner-" + UUID.randomUUID();
            insert(jdbc, "INSERT INTO accounts (username, password_hash, role) VALUES (?, ?, 'DINER')", dinerName, hash);

            var admin = new Session(base, json);
            var diner = new Session(base, json);
            var staff = new Session(base, json);
            admin.login(administrator);
            diner.login(dinerName);
            var submission = json.createObjectNode().put("stallId", stall).put("requestId", UUID.randomUUID().toString());
            submission.putArray("items").addObject().put("dishId", dish).put("quantity", 1).put("expectedPrice", 12.50);
            assertAcceptingOrders(diner, json, canteen, stall, false);
            assertEquals(409, diner.json("POST", "/api/orders", submission).statusCode());

            String staffSql = "INSERT INTO accounts (username, password_hash, role, stall_id) VALUES (?, ?, 'STAFF', ?)";
            String secondStaffName = "availability-staff-" + UUID.randomUUID();
            long first = insert(jdbc, staffSql, "availability-first-" + UUID.randomUUID(), hash, stall);
            long second = insert(jdbc, staffSql, secondStaffName, hash, stall);
            String firstEnabled = "/api/admin/accounts/" + first + "/enabled";
            String secondEnabled = "/api/admin/accounts/" + second + "/enabled";
            var disabled = json.createObjectNode().put("enabled", false);
            var enabled = json.createObjectNode().put("enabled", true);
            assertEquals(204, admin.json("PATCH", firstEnabled, disabled).statusCode());
            assertAcceptingOrders(diner, json, canteen, stall, true);
            var created = diner.json("POST", "/api/orders", submission);
            assertEquals(201, created.statusCode());

            assertEquals(204, admin.json("PATCH", secondEnabled, disabled).statusCode());
            assertAcceptingOrders(diner, json, canteen, stall, false);
            var replay = diner.json("POST", "/api/orders", submission);
            assertEquals(201, replay.statusCode());
            assertEquals(json.readTree(created.body()), json.readTree(replay.body()));
            submission.put("requestId", UUID.randomUUID().toString());
            assertEquals(409, diner.json("POST", "/api/orders", submission).statusCode());

            assertEquals(204, admin.json("PATCH", secondEnabled, enabled).statusCode());
            assertAcceptingOrders(diner, json, canteen, stall, true);
            assertEquals(201, diner.json("POST", "/api/orders", submission).statusCode());

            staff.login(secondStaffName);
            assertEquals(200, staff.json("PATCH", "/api/staff/stall", json.createObjectNode().put("acceptingOrders", false)).statusCode());
            assertEquals(204, admin.json("PATCH", secondEnabled, disabled).statusCode());
            assertEquals(204, admin.json("PATCH", secondEnabled, enabled).statusCode());
            assertAcceptingOrders(diner, json, canteen, stall, false);
            submission.put("requestId", UUID.randomUUID().toString());
            assertEquals(409, diner.json("POST", "/api/orders", submission).statusCode());
        }
    }

    @Test
    void archivedStallStopsNewBusinessAndKeepsOrderHistory() throws Exception {
        String administrator = "archive-admin-" + UUID.randomUUID();
        try (var application = startApplication("--canteen.admin.username=" + administrator,
                "--canteen.admin.password=" + PASSWORD)) {
            var jdbc = application.getBean(JdbcClient.class);
            var json = application.getBean(ObjectMapper.class);
            var base = URI.create("http://127.0.0.1:" + application.getEnvironment().getRequiredProperty("local.server.port"));
            var hash = application.getBean(PasswordEncoder.class).encode(PASSWORD);
            long canteen = insert(jdbc, "INSERT INTO canteens (name) VALUES (?)", "Archive test canteen");
            long stall = insert(jdbc, "INSERT INTO stalls (canteen_id, name) VALUES (?, ?)", canteen, "历史商家");
            long dish = insert(jdbc, "INSERT INTO dishes (stall_id, name, price, sale_status) VALUES (?, ?, 12.50, 'AVAILABLE')",
                    stall, "鸡腿饭");
            insert(jdbc, """
                    INSERT INTO daily_menu_stock (dish_id, biz_date, sale_price, planned_stock, remaining_stock)
                    VALUES (?, ?, 12.50, 3, 3)
                    """, dish, BusinessDay.today());
            String dinerName = "archive-diner-" + UUID.randomUUID();
            String staffName = "archive-staff-" + UUID.randomUUID();
            insert(jdbc, "INSERT INTO accounts (username, password_hash, role) VALUES (?, ?, 'DINER')", dinerName, hash);
            long staffId = insert(jdbc, "INSERT INTO accounts (username, password_hash, role, stall_id) VALUES (?, ?, 'STAFF', ?)",
                    staffName, hash, stall);

            var admin = new Session(base, json);
            var diner = new Session(base, json);
            var staff = new Session(base, json);
            admin.login(administrator);
            diner.login(dinerName);
            staff.login(staffName);
            String archivePath = "/api/admin/catalog/stalls/" + stall;
            assertEquals(403, staff.delete(archivePath).statusCode());

            var wishInput = json.createObjectNode().put("stallId", stall).put("dishName", "番茄汤").put("publishOnWall", true);
            assertEquals(201, diner.json("POST", "/api/wishes", wishInput).statusCode());
            var wish = json.readTree(diner.get("/api/wishes").body()).get(0);
            long wishId = wish.get("id").asLong();

            var submission = json.createObjectNode().put("stallId", stall).put("requestId", UUID.randomUUID().toString());
            submission.putArray("items").addObject().put("dishId", dish).put("quantity", 1).put("expectedPrice", 12.50);
            var created = diner.json("POST", "/api/orders", submission);
            assertEquals(201, created.statusCode());
            var order = json.readTree(created.body()).get("order");
            assertEquals("PREPARING", order.get("status").asText());
            long orderId = order.get("id").asLong();
            String staffOrder = "/api/staff/orders/" + orderId;
            assertEquals(409, admin.delete(archivePath).statusCode());
            assertEquals(200, staff.json("POST", staffOrder + "/ready", json.createObjectNode()).statusCode());
            assertEquals(409, admin.delete(archivePath).statusCode());
            var confirmation = json.createObjectNode().put("pickupBizDate", order.get("pickupBizDate").asText())
                    .put("pickupNumber", order.get("pickupNumber").asInt()).put("orderPageChecked", true);
            assertEquals(200, staff.json("POST", staffOrder + "/confirm-pickup", confirmation).statusCode());
            String dinerOrder = "/api/orders/" + orderId;
            var originalHistory = json.readTree(diner.get(dinerOrder).body());
            assertEquals("COMPLETED", originalHistory.get("order").get("status").asText());

            assertEquals(204, admin.delete(archivePath).statusCode());
            assertEquals(404, admin.delete(archivePath).statusCode());
            assertEquals(404, diner.get("/api/catalog/stalls/" + stall + "/menu").statusCode());
            assertEquals(0, json.readTree(diner.get("/api/catalog/canteens/" + canteen + "/stalls").body()).size());
            assertEquals(409, admin.delete("/api/admin/catalog/canteens/" + canteen).statusCode());

            assertEquals(401, staff.get(PROFILE_PATH).statusCode());
            assertEquals(401, staff.loginStatus(staffName));
            assertEquals(409, admin.json("PATCH", "/api/admin/accounts/" + staffId + "/enabled",
                    json.createObjectNode().put("enabled", true)).statusCode());
            var archivedAccount = find(json.readTree(admin.get("/api/admin/accounts").body()), "username", staffName);
            assertTrue(archivedAccount.get("stallArchived").asBoolean());
            assertFalse(archivedAccount.get("enabled").asBoolean());

            var history = diner.get(dinerOrder);
            assertEquals(200, history.statusCode());
            assertEquals(originalHistory, json.readTree(history.body()));
            var replay = diner.json("POST", "/api/orders", submission);
            assertEquals(201, replay.statusCode());
            assertEquals(originalHistory, json.readTree(replay.body()));
            submission.put("requestId", UUID.randomUUID().toString());
            assertEquals(404, diner.json("POST", "/api/orders", submission).statusCode());

            assertEquals(0, json.readTree(diner.get("/api/wishes/wall?stallId=" + stall).body()).size());
            assertEquals(404, diner.json("POST", "/api/wishes", wishInput).statusCode());
            String votePath = "/api/wishes/" + wishId + "/vote";
            assertEquals(404, diner.json("PUT", votePath, json.createObjectNode()).statusCode());
            assertEquals(204, diner.delete(votePath).statusCode());
            assertEquals(wishId, json.readTree(diner.get("/api/wishes").body()).get(0).get("id").asLong());
        }
    }

    private static JsonNode find(JsonNode entries, String key, String value) {
        for (JsonNode entry : entries) {
            if (value.equals(entry.get(key).asText())) return entry;
        }
        throw new AssertionError("Missing entry " + value);
    }

    private static void assertAcceptingOrders(Session session, ObjectMapper json, long canteen, long stall, boolean expected)
            throws Exception {
        var list = session.get("/api/catalog/canteens/" + canteen + "/stalls");
        assertEquals(200, list.statusCode());
        var listed = find(json.readTree(list.body()), "id", Long.toString(stall));
        assertEquals(expected, listed.get("acceptingOrders").asBoolean());
        var menu = session.get("/api/catalog/stalls/" + stall + "/menu");
        assertEquals(200, menu.statusCode());
        assertEquals(expected, json.readTree(menu.body()).get("stall").get("acceptingOrders").asBoolean());
    }

    private static final class Session {
        private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();
        private final URI base;
        private final ObjectMapper json;

        private Session(URI base, ObjectMapper json) {
            this.base = base;
            this.json = json;
        }

        private HttpResponse<String> get(String path) throws Exception {
            return client.send(request(path).GET().build(), HttpResponse.BodyHandlers.ofString());
        }

        private JsonNode profile() throws Exception {
            var response = get(PROFILE_PATH);
            assertEquals(200, response.statusCode());
            return json.readTree(response.body());
        }

        private void login(String username) throws Exception {
            assertEquals(204, loginStatus(username));
        }

        private int loginStatus(String username) throws Exception {
            return write("POST", "/api/auth/login", "application/x-www-form-urlencoded",
                    "username=" + username + "&password=" + PASSWORD).statusCode();
        }

        private HttpResponse<String> json(String method, String path, JsonNode body) throws Exception {
            return write(method, path, "application/json", json.writeValueAsString(body));
        }

        private HttpResponse<String> delete(String path) throws Exception {
            return write("DELETE", path, "application/json", "");
        }

        private HttpResponse<String> putProfile(String name, String contact) throws Exception {
            var body = json.createObjectNode().put("displayName", name);
            body.put("contactInfo", contact);
            return write("PUT", PROFILE_PATH, "application/json", json.writeValueAsString(body));
        }

        private HttpResponse<String> write(String method, String path, String type, String body) throws Exception {
            var token = json.readTree(get("/api/auth/csrf").body());
            return client.send(request(path).header("Content-Type", type)
                    .header(token.get("headerName").asText(), token.get("token").asText())
                    .method(method, HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        }

        private HttpRequest.Builder request(String path) {
            return HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(15));
        }
    }
}
