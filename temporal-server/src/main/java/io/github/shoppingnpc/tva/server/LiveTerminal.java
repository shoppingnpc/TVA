package io.github.shoppingnpc.tva.server;

import java.util.*;
import java.util.concurrent.*;
import java.io.IOException;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.*;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.socket.config.annotation.*;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.util.UriComponentsBuilder;

@Configuration
@EnableWebSocket
class SocketConfig implements WebSocketConfigurer {
    private final LiveTerminal terminal;
    SocketConfig(LiveTerminal terminal) { this.terminal = terminal; }

    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(terminal, "/ws/runs/{id}");
    }
}

/** 订阅先登记，再补读。每个连接只有一个写线程；通知只负责唤醒，数据库决定顺序。 */
@Component
public class LiveTerminal extends TextWebSocketHandler {
    private final JdbcTemplate db;
    private final Map<String, Feed> feeds = new ConcurrentHashMap<>();

    LiveTerminal(JdbcTemplate db) { this.db = db; }

    private final class Feed {
        final UUID run;
        final WebSocketSession socket;
        final BlockingQueue<Boolean> wake = new ArrayBlockingQueue<>(1);
        int cursor;

        Feed(UUID run, WebSocketSession socket, int cursor) {
            this.run = run;
            this.socket = socket;
            this.cursor = cursor;
        }

        void stream() {
            try {
                socket.sendMessage(new TextMessage("{\"type\":\"READY\"}"));
                while (socket.isOpen()) {
                    db.query("select payload from run_event where run_id=? and seq>? order by seq",
                            (rs, i) -> new TextMessage(rs.getString("payload")), run, cursor)
                            .forEach(this::send);
                    // 即使中间件掉线，也每五秒重新校准。
                    wake.poll(5, TimeUnit.SECONDS);
                }
            } catch (Exception ex) {
                try { socket.close(CloseStatus.SERVER_ERROR); } catch (IOException ignored) {}
            } finally {
                feeds.remove(socket.getId());
            }
        }

        void send(TextMessage msg) {
            try {
                socket.sendMessage(msg);
                cursor++;
            } catch (IOException ex) { throw new java.io.UncheckedIOException(ex); }
        }
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws IOException {
        try {
            var uri = UriComponentsBuilder.fromUri(session.getUri()).build();
            var parts = uri.getPathSegments();
            UUID id = UUID.fromString(parts.getLast());
            String after = uri.getQueryParams().getFirst("after");
            int cursor = after == null ? 0 : Integer.parseInt(after);
            if (cursor < 0 || !db.queryForObject(
                    "select exists(select 1 from case_run where id=? and last_seq>=?)",
                    Boolean.class, id, cursor)) {
                session.close(CloseStatus.POLICY_VIOLATION);
                return;
            }
            Feed feed = new Feed(id, session, cursor);
            feeds.put(session.getId(), feed);
            Thread.startVirtualThread(feed::stream);
        } catch (IllegalArgumentException ex) {
            session.close(CloseStatus.BAD_DATA);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Feed feed = feeds.remove(session.getId());
        if (feed != null) feed.wake.offer(true);
    }

    void notifyRun(UUID id) {
        feeds.values().forEach(f -> { if (id.equals(f.run)) f.wake.offer(true); });
    }
}
