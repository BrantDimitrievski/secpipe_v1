package ca.carleton.secpipe.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code scripts/eval/env-file.sh} (WO-L.10): the eval scripts load the API key from an untracked {@code <repo>/.env}.
 * Each test copies {@code smoke.sh} and {@code env-file.sh} into a temporary repo layout and runs
 * {@code smoke.sh --check-env}, which needs no jar, Docker or network.
 */
class EnvFileScriptTest {

    private static final String SECRET = "sk-or-v1-not-a-real-key-0123456789";

    private record Outcome(int exit, String stdout, String stderr) { }

    @TempDir
    Path repo;

    private static Path realScripts() {
        Path dir = Path.of("").toAbsolutePath();
        for (int i = 0; i < 4 && dir != null; i++, dir = dir.getParent()) {
            Path candidate = dir.resolve("scripts/eval");
            if (Files.isRegularFile(candidate.resolve("env-file.sh"))) {
                return candidate;
            }
        }
        throw new IllegalStateException("scripts/eval/env-file.sh not found above " + Path.of("").toAbsolutePath());
    }

    private void layout(String envFile) throws IOException {
        Path eval = Files.createDirectories(repo.resolve("scripts/eval"));
        for (String name : List.of("smoke.sh", "env-file.sh")) {
            Files.copy(realScripts().resolve(name), eval.resolve(name));
        }
        if (envFile != null) {
            Files.writeString(repo.resolve(".env"), envFile, StandardCharsets.UTF_8);
        }
    }

    private Outcome run(Map<String, String> env, String... cmd) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(cmd).directory(repo.toFile());
        pb.environment().clear();
        pb.environment().put("PATH", System.getenv("PATH"));
        pb.environment().putAll(env);
        Path out = Files.createTempFile("env-file", ".out");
        Path err = Files.createTempFile("env-file", ".err");
        try {
            pb.redirectOutput(out.toFile()).redirectError(err.toFile());
            Process p = pb.start();
            assertThat(p.waitFor(60, TimeUnit.SECONDS)).as("process finished").isTrue();
            return new Outcome(p.exitValue(), Files.readString(out, StandardCharsets.UTF_8),
                    Files.readString(err, StandardCharsets.UTF_8));
        } finally {
            Files.deleteIfExists(out);
            Files.deleteIfExists(err);
        }
    }

    private Outcome checkEnv(Map<String, String> env) throws IOException, InterruptedException {
        List<String> cmd = new ArrayList<>(List.of("bash", "scripts/eval/smoke.sh", "--provider", "openai-compatible",
                "--llm-base-url", "https://openrouter.ai/api/v1", "--check-env"));
        return run(env, cmd.toArray(String[]::new));
    }

    @Test
    void keyInEnvFileSatisfiesTheCheckAndIsNeverPrinted() throws Exception {
        layout("# comment\r\n\r\nexport OPENROUTER_API_KEY=\"" + SECRET + "\"\r\nOTHER=x");

        Outcome o = checkEnv(Map.of());

        assertThat(o.exit()).as(o.stderr()).isZero();
        assertThat(o.stdout()).contains("check-env: ok").doesNotContain(SECRET);
        assertThat(o.stderr()).doesNotContain(SECRET);
    }

    @Test
    void withoutEnvFileOrWhenSkippedTheKeyCheckFails() throws Exception {
        layout(null);
        assertThat(checkEnv(Map.of()).exit()).isEqualTo(2);

        Files.writeString(repo.resolve(".env"), "OPENROUTER_API_KEY=" + SECRET + "\n", StandardCharsets.UTF_8);
        assertThat(checkEnv(Map.of("SECPIPE_NO_ENV_FILE", "1")).exit()).isEqualTo(2);
    }

    @Test
    void malformedLineFailsWithoutEchoingIt() throws Exception {
        layout("OPENROUTER_API_KEY " + SECRET + "\n");

        Outcome o = checkEnv(Map.of());

        assertThat(o.exit()).isEqualTo(2);
        assertThat(o.stderr()).contains("hint:").doesNotContain(SECRET);
    }

    @Test
    void trackedEnvFileIsRefused() throws Exception {
        layout("OPENROUTER_API_KEY=" + SECRET + "\n");
        Map<String, String> git = Map.of("GIT_CONFIG_NOSYSTEM", "1", "HOME", repo.toString());
        assertThat(run(git, "git", "init", "-q").exit()).isZero();
        assertThat(run(git, "git", "add", "-f", ".env").exit()).isZero();

        Outcome o = checkEnv(Map.of());

        assertThat(o.exit()).isEqualTo(2);
        assertThat(o.stderr()).contains(".env is tracked by git").doesNotContain(SECRET);
    }
}
