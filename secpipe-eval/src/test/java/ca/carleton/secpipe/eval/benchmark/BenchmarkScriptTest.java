package ca.carleton.secpipe.eval.benchmark;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * {@code scripts/eval/benchmark.sh} options for an AI-on run (WO-E.12), checked with {@code --check-env} and
 * {@code --dry-run}, which need no jar, Benchmark checkout, Docker, key or network.
 */
class BenchmarkScriptTest {

    private static final String OPENROUTER = "https://openrouter.ai/api/v1";

    private record Outcome(int exit, String stdout, String stderr) { }

    private static Path script() {
        Path dir = Path.of("").toAbsolutePath();
        for (int i = 0; i < 4 && dir != null; i++, dir = dir.getParent()) {
            Path candidate = dir.resolve("scripts/eval/benchmark.sh");
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("scripts/eval/benchmark.sh not found above " + Path.of("").toAbsolutePath());
    }

    private static Outcome run(Map<String, String> env, String... args) throws IOException, InterruptedException {
        List<String> cmd = new ArrayList<>(List.of("bash", script().toString()));
        cmd.addAll(List.of(args));
        ProcessBuilder pb = new ProcessBuilder(cmd);
        Map<String, String> all = new HashMap<>(Map.of("PATH", System.getenv("PATH"), "HOME",
                System.getProperty("java.io.tmpdir"), "SECPIPE_NO_ENV_FILE", "1"));
        all.putAll(env);
        pb.environment().clear();
        pb.environment().putAll(all);
        Path out = Files.createTempFile("benchmark-script", ".out");
        Path err = Files.createTempFile("benchmark-script", ".err");
        try {
            pb.redirectOutput(out.toFile()).redirectError(err.toFile());
            Process p = pb.start();
            assertThat(p.waitFor(60, TimeUnit.SECONDS)).as("script finished").isTrue();
            return new Outcome(p.exitValue(), Files.readString(out, StandardCharsets.UTF_8),
                    Files.readString(err, StandardCharsets.UTF_8));
        } finally {
            Files.deleteIfExists(out);
            Files.deleteIfExists(err);
        }
    }

    @Test
    void checkEnvNeedsAKeyAndABaseUrlForOpenAiCompatible() throws Exception {
        assertThat(run(Map.of(), "--provider", "openai-compatible", "--llm-base-url", OPENROUTER, "--check-env")
                .exit()).isEqualTo(2);
        assertThat(run(Map.of("OPENROUTER_API_KEY", "x"), "--provider", "openai-compatible", "--check-env").exit())
                .as("no base URL").isEqualTo(2);
        Outcome ok = run(Map.of("OPENROUTER_API_KEY", "sk-or-secret-value"), "--provider", "openai-compatible",
                "--llm-base-url", OPENROUTER, "--check-env");
        assertThat(ok.exit()).isZero();
        assertThat(ok.stdout() + ok.stderr()).contains("check-env: ok").doesNotContain("sk-or-secret-value");
        assertThat(run(Map.of(), "--no-ai", "--check-env").exit()).isZero();
    }

    @Test
    void scanOptionsReachTheScanCommandAndAnLlmRunGetsAnExplicitBudget() throws Exception {
        Outcome o = run(Map.of(), "--provider", "openai-compatible", "--llm-base-url", OPENROUTER, "--model",
                "qwen/qwen4-35b-a3b", "--model-tier", "qwen/qwen4-35b-a3b=standard", "--max-sandbox-runs", "25",
                "--profile", "standard", "--enable-fixes", "suggest", "--dry-run");

        assertThat(o.exit()).as(o.stderr()).isZero();
        assertThat(o.stdout()).contains("--llm-provider openai-compatible --llm-base-url " + OPENROUTER
                + " --model qwen/qwen4-35b-a3b --model-tier qwen/qwen4-35b-a3b=standard --max-sandbox-runs 25"
                + " --profile standard --enable-fixes suggest --max-agent-calls 5000 --fail-on none");

        assertThat(run(Map.of(), "--provider", "openai-compatible", "--max-agent-calls", "12", "--dry-run").stdout())
                .contains("--max-agent-calls 12 ").doesNotContain("5000");
        assertThat(run(Map.of(), "--no-ai", "--dry-run").stdout()).doesNotContain("--max-agent-calls");
    }
}
