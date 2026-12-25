package cn.edu.nuist.canteen.wish;

import static cn.edu.nuist.canteen.MySqlTestSupport.insert;
import static cn.edu.nuist.canteen.MySqlTestSupport.startApplication;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;

import cn.edu.nuist.canteen.wish.WishController.StatusInput;
import cn.edu.nuist.canteen.wish.WishController.WishInput;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.server.ResponseStatusException;

class WishWallMySqlIT {

    @Test
    void twoDinersShareOneWishAndCanFollowItUntilItGoesLive() throws Exception {
        try (var application = startApplication()) {
            var jdbc = application.getBean(JdbcClient.class);
            var service = application.getBean(WishService.class);
            var wishes = application.getBean(WishMapper.class);
            long canteen = insert(jdbc, "INSERT INTO canteens (name) VALUES (?)", "Wish test");
            long stall = insert(jdbc, "INSERT INTO stalls (canteen_id, name) VALUES (?, ?)", canteen, "Noodle shop");
            long otherStall = insert(jdbc, "INSERT INTO stalls (canteen_id, name) VALUES (?, ?)", canteen, "Rice shop");
            long firstDiner = insertDiner(jdbc);
            long secondDiner = insertDiner(jdbc);

            service.submit(firstDiner, new WishInput(stall, "旧版心愿", "原有私密说明", null, null));
            assertTrue(wishes.findWall(stall, secondDiner).isEmpty());
            assertEquals("原有私密说明", wishes.findByStall(stall).getFirst().note());

            var start = new CyclicBarrier(2);
            var workers = Executors.newFixedThreadPool(2);
            boolean firstPublished;
            try {
                var first = workers.submit(() -> publish(service, start, firstDiner, stall, "番茄牛肉面"));
                var second = workers.submit(() -> publish(service, start, secondDiner, stall, "番茄 牛肉面"));
                firstPublished = first.get(20, SECONDS);
                assertNotEquals(firstPublished, second.get(20, SECONDS));
            } finally {
                workers.shutdownNow();
            }

            long supporter = firstPublished ? secondDiner : firstDiner;
            var wall = wishes.findWall(stall, supporter);
            assertEquals(1, wall.size());
            var wish = wall.getFirst();
            long id = wish.id();
            assertNull(wish.note());
            assertEquals("少盐", wishes.findByStall(stall).getFirst().note());
            assertEquals(1, wish.votes());

            service.vote(id, supporter, true);
            service.vote(id, supporter, true);
            assertEquals(2, wishes.findByDiner(supporter).getFirst().votes());
            service.vote(id, supporter, false);
            service.vote(id, supporter, false);
            assertEquals(1, wishes.findWall(stall, supporter).getFirst().votes());
            service.vote(id, supporter, true);

            service.submit(supporter, new WishInput(otherStall, "番茄牛肉面", "想加青菜", true, true));
            long author = firstPublished ? firstDiner : secondDiner;
            assertEquals("想加青菜", wishes.findWall(otherStall, author).getFirst().note());
            var review = new StatusInput(WishStatus.SUBMITTED, WishStatus.REVIEWING, null);
            var wrongStall = assertThrows(ResponseStatusException.class, () -> service.transition(id, otherStall, review));
            assertEquals(HttpStatus.NOT_FOUND, wrongStall.getStatusCode());
            var skip = new StatusInput(WishStatus.SUBMITTED, WishStatus.LIVE, null);
            assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                    () -> service.transition(id, stall, skip)).getStatusCode());
            service.transition(id, stall, review);
            service.transition(id, stall, new StatusInput(WishStatus.REVIEWING, WishStatus.ACCEPTED, "下周安排"));
            service.transition(id, stall, new StatusInput(WishStatus.ACCEPTED, WishStatus.LIVE, "今天上架"));

            var followed = wishes.findByDiner(supporter).stream().filter(item -> item.id() == id).findFirst().orElseThrow();
            assertEquals(WishStatus.LIVE, followed.status());
            assertEquals("今天上架", followed.statusNote());
            assertEquals(2, followed.votes());
        }
    }

    private static boolean publish(WishService service, CyclicBarrier start, long diner, long stall, String name)
            throws Exception {
        start.await(10, SECONDS);
        try {
            service.submit(diner, new WishInput(stall, name, "少盐", true, false));
            return true;
        } catch (ResponseStatusException conflict) {
            assertEquals(HttpStatus.CONFLICT, conflict.getStatusCode());
            return false;
        }
    }

    private static long insertDiner(JdbcClient jdbc) {
        return insert(jdbc, "INSERT INTO accounts (username, password_hash, role) VALUES (?, 'unused', 'DINER')",
                "wish-it-" + UUID.randomUUID());
    }
}
