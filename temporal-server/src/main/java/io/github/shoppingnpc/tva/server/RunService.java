package io.github.shoppingnpc.tva.server;

import java.util.*;
import java.io.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.http.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import io.github.shoppingnpc.tva.loki.CaseEngine;
import io.github.shoppingnpc.tva.loki.CaseEngine.*;

@Service
public class RunService {
    private static final String NOW = "floor(extract(epoch from clock_timestamp())*1000)::bigint";
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    final Script script;

    RunService(JdbcTemplate db, TransactionTemplate tx, ObjectMapper json) throws IOException {
        this.db = db;
        this.tx = tx;
        this.json = json;
        try (var in = getClass().getResourceAsStream("/scenarios/case-0001.json")) {
            script = json.readValue(in, Script.class);
        }
    }

    private String encode(Object value) {
        try { return json.writeValueAsString(value); }
        catch (IOException ex) { throw new UncheckedIOException(ex); }
    }

    private Script decode(String data) {
        try { return json.readValue(data, Script.class); }
        catch (IOException ex) { throw new UncheckedIOException(ex); }
    }

    private long now() { return db.queryForObject("select " + NOW, Long.class); }

    public ResponseEntity<String> command(UUID key, UUID target) {
        if (key == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        String request = target == null ? "start:" + script.id() : "reset:" + target;
        return tx.execute(t -> {
            if (db.update("insert into command_receipt(id,request_key) values (?,?) on conflict do nothing",
                    key, request) == 0) {
                var old = db.queryForMap("select * from command_receipt where id=?", key);
                if (!request.equals(old.get("request_key"))) throw new ResponseStatusException(HttpStatus.CONFLICT);
                return ResponseEntity.status((int)old.get("code")).body((String)old.get("response"));
            }
            UUID id = target == null ? UUID.randomUUID() : target;
            if (target == null) {
                db.update("insert into case_run(id,script,started,status,snapshot) values (?,?,?,'ACTIVE','{}')",
                        id, encode(script), now());
            }
            var result = advance(id, target != null);
            int code = target == null ? 201 : result.accepted ? 202 : 409;
            db.update("update command_receipt set code=?,response=? where id=?", code, result.body, key);
            return ResponseEntity.status(code).body(result.body);
        });
    }

    private record Result(boolean accepted, String body) {}

    /** 调用方开启事务。先锁运行，再取数据库时间，按发生顺序补齐未写入的事件。 */
    private Result advance(UUID id, boolean reset) {
        var rows = db.queryForList("select * from case_run where id=? for update", id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var row = rows.getFirst();
        long started = (long) row.get("started");
        long clock = Math.max(started, now());
        long elapsed = clock - started;
        Script frozen = decode((String) row.get("script"));
        Long command = (Long) row.get("reset_ms");
        boolean accepted = reset && command == null && elapsed < frozen.limit();
        if (accepted) command = elapsed;
        State state = CaseEngine.at(frozen, elapsed, command);
        int previous = (int) row.get("last_seq");
        for (var e : state.events().subList(previous, state.events().size())) {
            UUID eventId = UUID.randomUUID();
            var payload = json.valueToTree(e);
            var object = (com.fasterxml.jackson.databind.node.ObjectNode)payload;
            object.put("eventId",eventId.toString()).put("runId",id.toString())
                    .put("occurredAt",started + e.atMs()).put("schemaVersion",1);
            db.update("insert into run_event(event_id,run_id,seq,occurred_ms,payload) values (?,?,?,?,?)",
                    eventId,id,e.seq(),started + e.atMs(),encode(object));
        }
        var view = new LinkedHashMap<String,Object>();
        view.put("runId", id);
        view.put("caseId", frozen.id());
        view.put("status", state.status());
        view.put("startedAt", started);
        view.put("redlineAt", started + frozen.limit());
        view.put("resetDueAt", command == null ? null : started + command + frozen.resetDurationMs());
        view.put("serverTime", clock);
        view.put("evidence", state.evidence());
        view.put("lastSeq", state.events().size());
        view.put("deviationBp", state.events().getLast().deviationBp());
        String body = encode(view);
        if (previous != state.events().size()) {
            db.update("update case_run set reset_ms=?, next_due=?, last_seq=?, status=?, snapshot=? where id=?",
                    command, state.nextMs() == null ? null : started + state.nextMs(),
                    state.events().size(),state.status().name(),body,id);
        }
        return new Result(accepted, body);
    }

    public void advanceDue() {
        for (UUID id : db.queryForList("select id from case_run where next_due <= " + NOW +
                " order by next_due limit 100", UUID.class)) {
            tx.executeWithoutResult(t -> advance(id,false));
        }
    }

    public String snapshot(UUID id) { return tx.execute(t -> advance(id,false).body); }

    public String events(UUID id, int after) {
        if (after < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if (!db.queryForObject("select exists(select 1 from case_run where id=?)", Boolean.class, id))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return "[" + String.join(",",db.queryForList(
                "select payload from run_event where run_id=? and seq>? order by seq",String.class,id,after)) + "]";
    }

    public String archive() {
        // 档案异步生成，索引尚未到达时仍可查询已结案运行。
        return "[" + String.join(",",db.queryForList(
                """
                select r.snapshot from case_run r
                left join case_archive a on a.run_id=r.id
                where r.next_due is null
                order by coalesce(a.closed_ms, (select max(occurred_ms) from run_event e
                                                where e.run_id=r.id)) desc
                limit 100
                """, String.class)) + "]";
    }
}
