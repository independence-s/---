package cn.edu.nuist.canteen.order;

import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;

import cn.edu.nuist.canteen.account.ActiveSessions;
import cn.edu.nuist.canteen.account.CanteenPrincipal;
import jakarta.servlet.http.HttpSession;

import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Component
class OrderStreams {
    private final ActiveSessions sessions;
    private final ConcurrentMap<SseEmitter, Subscription> streams = new ConcurrentHashMap<>();

    OrderStreams(ActiveSessions sessions) {
        this.sessions = sessions;
    }

    SseEmitter connect(CanteenPrincipal principal, HttpSession session) {
        if (session == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        var emitter = new SseEmitter(0L);
        var subscription = new Subscription(principal, session, new AtomicBoolean());
        emitter.onCompletion(() -> streams.remove(emitter));
        emitter.onTimeout(() -> close(emitter));
        emitter.onError(error -> streams.remove(emitter));
        streams.put(emitter, subscription);
        send(emitter, subscription, SseEmitter.event().comment("connected").reconnectTime(3000));
        return emitter;
    }

    @TransactionalEventListener
    void orderChanged(OrderChanged change) {
        streams.values().forEach(subscription -> {
            if (subscription.matches(change)) subscription.pending().set(true);
        });
    }

    // Coalesce updates and keep socket writes out of the order transaction thread.
    @Scheduled(fixedDelay = 200)
    void sendUpdates() {
        streams.forEach((emitter, subscription) -> {
            if (subscription.pending().getAndSet(false)) {
                send(emitter, subscription, SseEmitter.event().name("orders-changed").data("refresh"));
            }
        });
    }

    @Scheduled(fixedDelay = 15000, initialDelay = 15000)
    void heartbeat() {
        streams.forEach((emitter, subscription) -> send(emitter, subscription, SseEmitter.event().comment("heartbeat")));
    }

    private void send(SseEmitter emitter, Subscription subscription, SseEmitter.SseEventBuilder event) {
        try {
            subscription.session().getCreationTime();
            if (sessions.isActive(subscription.principal())) emitter.send(event);
            else close(emitter);
        } catch (IOException disconnected) {
            streams.remove(emitter);
        } catch (IllegalStateException | DataAccessException unavailable) {
            close(emitter);
        }
    }

    private void close(SseEmitter emitter) {
        if (streams.remove(emitter) != null) emitter.complete();
    }

    private record Subscription(CanteenPrincipal principal, HttpSession session, AtomicBoolean pending) {
        boolean matches(OrderChanged change) {
            return principal.stallId() == null ? principal.accountId() == change.dinerId()
                    : principal.stallId() == change.stallId();
        }
    }
}
