package io.github.shoppingnpc.tva.server;

import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.apache.pulsar.client.api.*;
import org.slf4j.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

/** 单实例发件箱。发送成功后才标记；重复投递由订阅方按运行和序号处理。 */
@RestController
public class EventRelay {
    private static final Logger log = LoggerFactory.getLogger(EventRelay.class);
    private final JdbcTemplate db;
    private final LiveTerminal terminal;
    private final ObjectMapper json;
    private final AtomicLong liveCount = new AtomicLong();
    private volatile boolean running;
    private volatile boolean connected;
    private Thread worker;

    @Value("${tva.pulsar.enabled}") boolean enabled;
    @Value("${tva.pulsar.url}") String url;
    @Value("${tva.pulsar.topic}") String topic;

    EventRelay(JdbcTemplate db, LiveTerminal terminal, ObjectMapper json) {
        this.db = db;
        this.terminal = terminal;
        this.json = json;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if (!enabled) return;
        running = true;
        worker = Thread.ofPlatform().daemon().name("tva-outbox").start(this::run);
    }

    @PreDestroy
    public void stop() {
        running = false;
        if (worker != null) worker.interrupt();
    }

    @GetMapping("/api/relay")
    public Map<String,Object> stats() {
        return Map.of("enabled", enabled, "connected", connected, "liveDeliveries", liveCount.get(),
                "pending", db.queryForObject("select count(*) from run_event where published_at is null", Long.class),
                "archived", db.queryForObject("select count(*) from case_archive", Long.class));
    }

    private void run() {
        while (running) {
            try (var client = PulsarClient.builder().serviceUrl(url)
                    .operationTimeout(5,TimeUnit.SECONDS).ioThreads(1).listenerThreads(2).build()) {
                var live = subscribe(client, "terminal-live", false);
                var archive = subscribe(client, "case-archive", true);
                var producer = client.newProducer(Schema.STRING).topic(topic)
                        .enableBatching(false).sendTimeout(3,TimeUnit.SECONDS).create();
                while (running) {
                    connected = live.isConnected() && archive.isConnected() && producer.isConnected();
                    var rows = db.queryForList("""
                            select run_id,event_id,payload from run_event where published_at is null
                            order by recorded_at,run_id,seq limit 64
                            """);
                    if (rows.isEmpty()) Thread.sleep(200);
                    for (var row : rows) {
                        producer.newMessage().key(row.get("run_id").toString()).value((String)row.get("payload")).send();
                        db.update("update run_event set published_at=now() where event_id=?", row.get("event_id"));
                    }
                }
            } catch (Exception ex) {
                if (running) log.warn("事件分发暂不可用，保留待发布记录", ex);
            } finally {
                connected = false;
            }
            if (running) {
                try { Thread.sleep(2000); } catch (InterruptedException ex) { return; }
            }
        }
    }

    private Consumer<String> subscribe(PulsarClient client, String name, boolean archive) throws PulsarClientException {
        return client.newConsumer(Schema.STRING).topic(topic).subscriptionName(name)
                .subscriptionInitialPosition(SubscriptionInitialPosition.Earliest)
                .subscriptionType(SubscriptionType.Exclusive)
                .negativeAckRedeliveryDelay(3, TimeUnit.SECONDS)
                .messageListener((consumer, msg) -> {
                    try {
                        var event = json.readTree(msg.getValue());
                        UUID id = UUID.fromString(event.required("runId").asText());
                        String type = event.required("type").asText();
                        if (!archive) {
                            terminal.notifyRun(id);
                            liveCount.incrementAndGet();
                        } else if ("PRUNED".equals(type) || "BREACHED".equals(type)) {
                            db.update("""
                                insert into case_archive(run_id,last_seq,outcome,closed_ms)
                                values(?,?,?,?) on conflict(run_id) do update
                                set last_seq=excluded.last_seq,outcome=excluded.outcome,closed_ms=excluded.closed_ms
                                where case_archive.last_seq < excluded.last_seq
                                """,id,event.required("seq").asInt(),type,event.required("occurredAt").asLong());
                        }
                        consumer.acknowledge(msg);
                    } catch (Exception ex) {
                        log.warn("订阅 {} 处理失败，消息 {}", name, msg.getMessageId(), ex);
                        consumer.negativeAcknowledge(msg);
                    }
                }).subscribe();
    }
}
