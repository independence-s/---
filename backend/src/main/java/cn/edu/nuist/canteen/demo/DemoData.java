package cn.edu.nuist.canteen.demo;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Order(0)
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
        boolean existing = jdbc.sql("SELECT id FROM accounts WHERE username = 'demo-diner'")
                .query(Long.class).optional().isPresent();
        if (existing && password.isBlank()) {
            return;
        }
        if (password.isBlank() || password.length() < 12 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalStateException("CANTEEN_DEMO_PASSWORD must be at least 12 characters and at most 72 UTF-8 bytes");
        }

        long first;
        long rice;
        long noodles;
        if (existing) {
            // Upgrade only the original demonstration shops, keeping their IDs and edited dishes.
            var original = jdbc.sql("""
                    SELECT c.id AS canteen, r.id AS rice, n.id AS noodles
                    FROM canteens c
                    JOIN stalls r ON r.canteen_id = c.id
                    JOIN accounts a ON a.stall_id = r.id AND a.username = 'demo-staff'
                    JOIN stalls n ON n.canteen_id = c.id
                    JOIN accounts b ON b.stall_id = n.id AND b.username = 'demo-staff-2'
                    WHERE c.name = '示例食堂' AND r.name = '一号窗口 · 米饭套餐' AND n.name = '二号窗口 · 面食'
                    FOR UPDATE
                    """).query(OriginalShops.class).optional();
            if (original.isEmpty()) {
                upgradeTwoCanteens();
                return;
            }
            first = original.get().canteen();
            rice = original.get().rice();
            noodles = original.get().noodles();
            jdbc.sql("UPDATE canteens SET name = '中苑老食堂' WHERE id = ?").param(first).update();
            jdbc.sql("UPDATE stalls SET name = '家常快餐' WHERE id = ?").param(rice).update();
            jdbc.sql("UPDATE stalls SET name = '老街面馆' WHERE id = ?").param(noodles).update();
        } else {
            jdbc.sql("INSERT INTO accounts (username, password_hash, role) VALUES ('demo-diner', ?, 'DINER')")
                    .param(encoder.encode(password)).update();
            first = insert("INSERT INTO canteens (name) VALUES (?)", "中苑老食堂");
            rice = merchant(first, 1, "家常快餐", "demo-staff");
            noodles = merchant(first, 1, "老街面馆", "demo-staff-2");
            dish(rice, "鸡腿饭", 1350);
            dish(rice, "番茄炒蛋饭", 900);
            jdbc.sql("INSERT INTO dishes (stall_id, name, price, sale_status) VALUES (?, '时蔬汤', 2.00, 'SOLD_OUT')")
                    .param(rice).update();
            dish(noodles, "牛肉面", 1400);
            dish(noodles, "番茄鸡蛋面", 1000);
        }

        dish(rice, "米饭", 100);
        dish(rice, "红烧肉", 650);
        dish(rice, "鱼香肉丝", 500);
        dish(rice, "番茄炒蛋", 350);
        dish(rice, "清炒时蔬", 200);
        dish(rice, "麻婆豆腐", 300);
        dish(noodles, "雪菜肉丝面", 1000);
        dish(noodles, "青椒肉丝面", 1100);
        dish(noodles, "大排面", 1300);
        dish(noodles, "葱油拌面", 800);
        dish(noodles, "煎蛋", 150);

        long duck = merchant(first, 2, "金陵鸭腿饭", "demo-staff-3");
        dish(duck, "招牌鸭腿饭", 1400);
        dish(duck, "烧鸭双拼饭", 1650);
        dish(duck, "卤肉饭", 1200);
        dish(duck, "卤蛋", 150);
        dish(duck, "烫青菜", 250);

        long special = merchant(first, 2, "西北特色面", "demo-staff-4");
        dish(special, "油泼面", 1100);
        dish(special, "岐山臊子面", 1300);
        dish(special, "牛肉刀削面", 1500);
        dish(special, "羊肉烩面", 1600);

        long second = insert("INSERT INTO canteens (name) VALUES (?)", "西苑老食堂");
        long wok = merchant(second, 1, "小碗菜自选快餐", "demo-staff-5");
        dish(wok, "米饭", 100);
        dish(wok, "宫保鸡丁", 550);
        dish(wok, "土豆烧牛肉", 800);
        dish(wok, "蒜蓉西兰花", 300);
        dish(wok, "醋溜土豆丝", 200);
        dish(wok, "紫菜蛋汤", 200);

        long soup = merchant(second, 1, "淮南牛肉汤", "demo-staff-6");
        dish(soup, "牛肉粉丝汤", 1200);
        dish(soup, "牛杂汤", 1300);
        dish(soup, "牛肉汤配烧饼", 1400);
        dish(soup, "烧饼", 200);

        long spicy = merchant(second, 2, "山城小面", "demo-staff-7");
        dish(spicy, "重庆小面", 900);
        dish(spicy, "豌杂面", 1200);
        dish(spicy, "红烧牛肉面", 1500);
        dish(spicy, "酸辣粉", 1000);

        long claypot = merchant(second, 2, "广式煲仔饭", "demo-staff-8");
        dish(claypot, "腊味煲仔饭", 1400);
        dish(claypot, "香菇滑鸡煲仔饭", 1300);
        dish(claypot, "豉汁排骨煲仔饭", 1500);
        dish(claypot, "荷包蛋", 150);
        addEastCanteen();
    }

    private void upgradeTwoCanteens() {
        // Only rename the two original demo halls identified by their merchant accounts.
        int renamed = jdbc.sql("""
                UPDATE canteens c
                JOIN stalls s ON s.canteen_id = c.id
                JOIN accounts a ON a.stall_id = s.id
                SET c.name = CASE a.username WHEN 'demo-staff' THEN '中苑老食堂' ELSE '西苑老食堂' END
                WHERE (a.username = 'demo-staff' AND c.name = '第一食堂')
                   OR (a.username = 'demo-staff-5' AND c.name = '第二食堂')
                """).update();
        if (renamed > 0 && jdbc.sql("SELECT id FROM canteens WHERE name = '东苑新食堂' LIMIT 1")
                .query(Long.class).optional().isEmpty()) {
            addEastCanteen();
        }
    }

    private void addEastCanteen() {
        long east = insert("INSERT INTO canteens (name) VALUES (?)", "东苑新食堂");
        long rice = merchant(east, 1, "台式卤肉饭", "demo-staff-9");
        dish(rice, "招牌卤肉饭", 1200);
        dish(rice, "卤肉鸡排双拼饭", 1600);
        dish(rice, "卤蛋", 150);
        dish(rice, "烫青菜", 250);

        long noodles = merchant(east, 1, "苏式汤面", "demo-staff-10");
        dish(noodles, "阳春面", 700);
        dish(noodles, "焖肉面", 1300);
        dish(noodles, "爆鱼面", 1500);
        dish(noodles, "荷包蛋", 150);

        long wok = merchant(east, 2, "农家小炒", "demo-staff-11");
        dish(wok, "米饭", 100);
        dish(wok, "辣椒炒肉", 650);
        dish(wok, "家常豆腐", 350);
        dish(wok, "手撕包菜", 250);

        long dumplings = merchant(east, 2, "北方水饺", "demo-staff-12");
        dish(dumplings, "白菜猪肉水饺", 1100);
        dish(dumplings, "韭菜鸡蛋水饺", 1000);
        dish(dumplings, "三鲜水饺", 1400);
        dish(dumplings, "酸辣汤", 300);
    }

    private record OriginalShops(long canteen, long rice, long noodles) {
    }

    private long merchant(long canteen, int floor, String name, String username) {
        long id = insert("INSERT INTO stalls (canteen_id, floor_number, name) VALUES (?, ?, ?)", canteen, floor, name);
        jdbc.sql("INSERT INTO accounts (username, password_hash, role, stall_id) VALUES (?, ?, 'STAFF', ?)")
                .params(username, encoder.encode(password), id).update();
        return id;
    }

    private void dish(long merchant, String name, int cents) {
        jdbc.sql("""
                INSERT INTO dishes (stall_id, name, price, sale_status)
                SELECT ?, ?, ?, 'AVAILABLE'
                WHERE NOT EXISTS (SELECT 1 FROM dishes WHERE stall_id = ? AND name = ?)
                """).params(merchant, name, BigDecimal.valueOf(cents, 2), merchant, name).update();
    }

    private long insert(String sql, Object... values) {
        var key = new GeneratedKeyHolder();
        jdbc.sql(sql).params(values).update(key, "id");
        return Objects.requireNonNull(key.getKey()).longValue();
    }
}
