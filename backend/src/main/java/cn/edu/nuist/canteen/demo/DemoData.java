package cn.edu.nuist.canteen.demo;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(name = "canteen.demo.enabled", havingValue = "true")
class DemoData implements ApplicationRunner {

    private final JdbcClient jdbc;
    private final PasswordEncoder encoder;
    private final String password;

    DemoData(JdbcClient jdbc, PasswordEncoder encoder, @Value("${canteen.demo.password}") String password) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.password = password;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (jdbc.sql("SELECT id FROM accounts WHERE username = 'demo-diner'").query(Long.class).optional().isPresent()) {
            return;
        }

        if (password.isBlank() || password.length() < 12 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalStateException("CANTEEN_DEMO_PASSWORD must be at least 12 characters and at most 72 UTF-8 bytes");
        }

        long canteen = insert("INSERT INTO canteens (name) VALUES (?)", "示例食堂");
        long riceStall = insert("INSERT INTO stalls (canteen_id, name) VALUES (?, ?)", canteen, "一号窗口 · 米饭套餐");
        long noodleStall = insert("INSERT INTO stalls (canteen_id, name) VALUES (?, ?)", canteen, "二号窗口 · 面食");

        jdbc.sql("""
                INSERT INTO dishes (stall_id, name, price, sale_status) VALUES
                    (?, '鸡腿饭', 13.50, 'AVAILABLE'),
                    (?, '番茄炒蛋饭', 9.00, 'AVAILABLE'),
                    (?, '时蔬汤', 2.00, 'SOLD_OUT'),
                    (?, '牛肉面', 14.00, 'AVAILABLE'),
                    (?, '番茄鸡蛋面', 10.00, 'AVAILABLE')
                """).params(riceStall, riceStall, riceStall, noodleStall, noodleStall).update();

        jdbc.sql("""
                INSERT INTO accounts (username, password_hash, role, stall_id) VALUES
                    ('demo-diner', ?, 'DINER', NULL),
                    ('demo-staff', ?, 'STAFF', ?),
                    ('demo-staff-2', ?, 'STAFF', ?)
                """).params(encoder.encode(password), encoder.encode(password), riceStall,
                encoder.encode(password), noodleStall).update();
    }

    private long insert(String sql, Object... values) {
        var key = new GeneratedKeyHolder();
        jdbc.sql(sql).params(values).update(key, "id");
        return Objects.requireNonNull(key.getKey()).longValue();
    }
}
