package cn.edu.nuist.canteen;

import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;

public final class MySqlTestSupport {

    private MySqlTestSupport() {
    }

    public static ConfigurableApplicationContext startApplication(String... extraOptions) {
        var options = new ArrayList<>(List.of(
                "--server.port=0",
                "--spring.datasource.url=" + requiredEnv("CANTEEN_TEST_DB_URL"),
                "--spring.datasource.username=" + requiredEnv("CANTEEN_TEST_DB_USERNAME"),
                "--spring.datasource.password=" + System.getenv().getOrDefault("CANTEEN_TEST_DB_PASSWORD", ""),
                "--canteen.demo.enabled=false",
                "--canteen.redis.enabled=false"));
        options.addAll(List.of(extraOptions));
        return new SpringApplicationBuilder(CanteenApplication.class).run(options.toArray(String[]::new));
    }

    public static long insert(JdbcClient jdbc, String sql, Object... parameters) {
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
}
