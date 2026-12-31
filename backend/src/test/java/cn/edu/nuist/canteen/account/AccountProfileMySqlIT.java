package cn.edu.nuist.canteen.account;

import static cn.edu.nuist.canteen.MySqlTestSupport.insert;
import static cn.edu.nuist.canteen.MySqlTestSupport.startApplication;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;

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
        }
    }

    private static JsonNode find(JsonNode entries, String key, String value) {
        for (JsonNode entry : entries) {
            if (value.equals(entry.get(key).asText())) return entry;
        }
        throw new AssertionError("Missing entry " + value);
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
