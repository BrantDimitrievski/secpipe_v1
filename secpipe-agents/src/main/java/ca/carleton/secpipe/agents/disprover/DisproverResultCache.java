package ca.carleton.secpipe.agents.disprover;

import ca.carleton.secpipe.agents.runner.AgentOutcome;
import ca.carleton.secpipe.contracts.agent.AgentOutputs.DisproverResult;
import ca.carleton.secpipe.contracts.json.AgentOutputCodec;
import ca.carleton.secpipe.contracts.json.ContractJson;
import ca.carleton.secpipe.contracts.pipeline.RunContext;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Per-candidate resume file for the disprover (WO-G.14): one JSON line per {@code Ok} outcome, appended and closed
 * (so flushed) as soon as it is obtained, so a crash loses at most the calls still in flight. Fields: {@code key},
 * {@code fingerprint}, {@code agent_id}, {@code attempts}, {@code model}, {@code result} (the contract encoding of
 * the {@link DisproverResult}). Unreadable lines are skipped with a warning, never repaired.
 */
final class DisproverResultCache {

    static final String FILE_NAME = "disprover-results.jsonl";

    /** A cached {@code Ok} outcome. */
    record Entry(DisproverResult result, String agentId, int attempts) { }

    private final Optional<Path> file;
    private final RunContext.RunLog log;
    private final Map<String, Entry> entries;

    private DisproverResultCache(Optional<Path> file, RunContext.RunLog log, Map<String, Entry> entries) {
        this.file = file;
        this.log = log;
        this.entries = Map.copyOf(entries);
    }

    /** Loads {@code file} if it exists; an empty path gives a cache that neither reads nor writes. */
    static DisproverResultCache load(Optional<Path> file, RunContext.RunLog log) {
        Map<String, Entry> entries = new HashMap<>();
        if (file.isPresent() && Files.isRegularFile(file.get())) {
            List<String> lines;
            try {
                lines = Files.readAllLines(file.get(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                log.warn("disprover cache: cannot read " + file.get().getFileName() + ", starting without it: "
                        + e.getMessage());
                lines = List.of();
            }
            for (int i = 0; i < lines.size(); i++) {
                if (lines.get(i).isBlank()) {
                    continue;
                }
                try {
                    JsonNode n = ContractJson.mapper().readTree(lines.get(i));
                    DisproverResult r = AgentOutputCodec.read(n.required("result").toString(), DisproverResult.class);
                    entries.put(n.required("key").stringValue(),
                            new Entry(r, n.required("agent_id").stringValue(), n.required("attempts").asInt()));
                } catch (JacksonException | ContractJson.ContractJsonException | IllegalArgumentException e) {
                    log.warn("disprover cache: skipping unreadable line " + (i + 1) + ": " + e.getMessage());
                }
            }
        }
        return new DisproverResultCache(file, log, entries);
    }

    Optional<Entry> get(String key) {
        return Optional.ofNullable(entries.get(key));
    }

    /** Appends one {@code Ok} outcome; called from worker threads, so appends are serialized. */
    synchronized void append(String key, String fingerprint, AgentOutcome.Ok<DisproverResult> ok) {
        if (file.isEmpty()) {
            return;
        }
        ObjectNode n = ContractJson.mapper().createObjectNode();
        n.put("key", key);
        n.put("fingerprint", fingerprint);
        n.put("agent_id", ok.agentId());
        n.put("attempts", ok.attempts());
        n.put("model", ok.model().modelId());
        n.set("result", AgentOutputCodec.toTree(ok.value()));
        try {
            Files.createDirectories(file.get().toAbsolutePath().getParent());
            Files.writeString(file.get(), ContractJson.mapper().writeValueAsString(n) + "\n", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            log.warn("disprover cache: cannot append to " + file.get().getFileName() + ": " + e.getMessage());
        }
    }

    /**
     * The resume key: SHA-256 of the disprover model id, the prompt template hash and the input. Record
     * {@code toString} is a stable serialization here: every component is a record, string, list, enum or Optional.
     */
    static String key(String modelId, DisproverInput input) {
        String text = modelId + "\n" + DisproverAgent.promptSha256() + "\n" + input;
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
