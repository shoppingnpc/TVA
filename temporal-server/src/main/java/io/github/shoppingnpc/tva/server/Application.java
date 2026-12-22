package io.github.shoppingnpc.tva.server;

import java.util.*;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@SpringBootApplication
@EnableScheduling
public class Application {
    public static void main(String[] args) { SpringApplication.run(Application.class, args); }
}

@RestController
@RequestMapping(value="/api", produces=MediaType.APPLICATION_JSON_VALUE)
class RunController {
    private final RunService runs;
    RunController(RunService runs) { this.runs = runs; }

    record Start(UUID commandId, String caseId) {}
    record Reset(UUID commandId) {}

    @PostMapping("/runs")
    public ResponseEntity<String> start(@RequestBody Start cmd) {
        if (!runs.script.id().equals(cmd.caseId())) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return runs.command(cmd.commandId(), null);
    }

    @PostMapping("/runs/{id}/reset")
    public ResponseEntity<String> reset(@PathVariable("id") UUID id, @RequestBody Reset cmd) {
        return runs.command(cmd.commandId(), id);
    }

    @GetMapping("/runs/{id}")
    public String snapshot(@PathVariable("id") UUID id) { return runs.snapshot(id); }

    @GetMapping("/runs/{id}/events")
    public String events(@PathVariable("id") UUID id, @RequestParam(value="after", defaultValue="0") int after) {
        return runs.events(id, after);
    }

    @GetMapping("/archive")
    public String archive() { return runs.archive(); }

    @Scheduled(fixedDelay=250)
    public void tick() { runs.advanceDue(); }
}
