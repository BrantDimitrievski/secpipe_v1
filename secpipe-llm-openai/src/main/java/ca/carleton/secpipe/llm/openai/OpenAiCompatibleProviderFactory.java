package ca.carleton.secpipe.llm.openai;

import ca.carleton.secpipe.contracts.agent.AgentRole;
import ca.carleton.secpipe.contracts.config.ProviderMode;
import ca.carleton.secpipe.contracts.config.SecPipeConfig;
import ca.carleton.secpipe.contracts.spi.LlmProviderFactory;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The {@code openai-compatible} provider: any Chat Completions server at {@code --llm-base-url}. The key is optional
 * only for a server on this machine (loopback host).
 */
public final class OpenAiCompatibleProviderFactory implements LlmProviderFactory {

    private static final List<String> KEY_VARIABLES = List.of("OPENAI_API_KEY", "OPENROUTER_API_KEY");

    @Override
    public ProviderMode mode() {
        return ProviderMode.OPENAI_COMPATIBLE;
    }

    /** No defaults: the server's model names are unknown, so {@code --model} / {@code --model-for} must be set. */
    @Override
    public Map<AgentRole, String> defaultModels() {
        return Map.of();
    }

    @Override
    public Optional<String> probe(SecPipeConfig config, Map<String, String> env) {
        if (config.llmBaseUrl().isEmpty() || config.llmBaseUrl().get().isBlank()) {
            return Optional.of("openai-compatible needs a base URL\nhint: pass --llm-base-url (or llm-base-url)");
        }
        // A local server (Ollama, vLLM) may need no key; a remote one such as OpenRouter always does.
        if (!local(config.llmBaseUrl().get()) && OpenAiCompatibleSupport.key(env, KEY_VARIABLES).isEmpty()) {
            return Optional.of("no API key for openai-compatible at " + config.llmBaseUrl().get()
                    + "\nhint: set SECPIPE_API_KEY, OPENAI_API_KEY or OPENROUTER_API_KEY "
                    + "(scripts/eval read <repo>/.env)");
        }
        return Optional.empty();
    }

    static boolean local(String baseUrl) {
        try {
            String host = URI.create(baseUrl.strip()).getHost();
            return host != null && (host.equals("localhost") || host.equals("127.0.0.1") || host.equals("[::1]")
                    || host.equals("::1") || host.endsWith(".localhost"));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    @Override
    public ProviderClient create(SecPipeConfig config, Map<String, String> env) {
        return new OpenAiChatClient(config.llmBaseUrl().orElseThrow(), env, KEY_VARIABLES, false, false);
    }
}
