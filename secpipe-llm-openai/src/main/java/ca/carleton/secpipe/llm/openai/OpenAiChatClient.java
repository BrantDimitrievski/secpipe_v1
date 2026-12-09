package ca.carleton.secpipe.llm.openai;

import ca.carleton.secpipe.contracts.spi.LlmClient;
import ca.carleton.secpipe.contracts.spi.LlmProviderFactory.ProviderClient;
import ca.carleton.secpipe.contracts.spi.LlmProviderFactory.RateLimitedException;
import ca.carleton.secpipe.contracts.spi.LlmProviderFactory.RawCompletion;
import ca.carleton.secpipe.llm.ProviderStatusException;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Chat Completions client over java.net.http. Reads the key from the env map on every call. */
final class OpenAiChatClient implements ProviderClient {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    // A reasoning model writing up to 24,000 tokens can take several minutes; 2 minutes cut such replies off.
    private static final Duration REQUEST_TIMEOUT = Duration.ofMinutes(10);

    private final URI endpoint;
    private final Map<String, String> env;
    private final List<String> providerKeyVariables;
    private final boolean keyRequired;
    private final boolean official;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();

    /** {@code official}: api.openai.com semantics (max_completion_tokens, no temperature). */
    OpenAiChatClient(String baseUrl, Map<String, String> env, List<String> providerKeyVariables, boolean keyRequired,
                     boolean official) {
        String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.endpoint = URI.create(base + "/chat/completions");
        this.env = env;
        this.providerKeyVariables = List.copyOf(providerKeyVariables);
        this.keyRequired = keyRequired;
        this.official = official;
    }

    @Override
    public RawCompletion complete(String modelId, LlmClient.Request request) throws Exception {
        Optional<String> key = OpenAiCompatibleSupport.key(env, providerKeyVariables);
        if (key.isEmpty() && keyRequired) {
            throw new ProviderStatusException(401,
                    "no API key\nhint: set SECPIPE_API_KEY or " + String.join(" or ", providerKeyVariables));
        }
        HttpRequest.Builder builder = HttpRequest.newBuilder(endpoint).timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body(modelId, request)));
        key.ifPresent(k -> builder.header("Authorization", "Bearer " + k));
        HttpResponse<String> response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        return parse(response);
    }

    private String body(String modelId, LlmClient.Request r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("model", modelId);
        m.put("messages", List.of(
                Map.of("role", "system", "content", r.systemPrompt()),
                Map.of("role", "user", "content", r.userPrompt())));
        // json_object, not json_schema: on OpenRouter one qwen4 host (Makora) answered a strict schema with filler
        // ("description": "d") in 4 of 4 probes, while json_object plus the prompt's field list was right 4 of 4.
        m.put("response_format", Map.of("type", "json_object"));
        if (official) {
            m.put("max_completion_tokens", r.maxOutputTokens());
        } else {
            m.put("max_tokens", r.maxOutputTokens());
            m.put("temperature", r.temperature());
        }
        return MAPPER.writeValueAsString(m);
    }

    private RawCompletion parse(HttpResponse<String> response) throws Exception {
        int status = response.statusCode();
        if (status == 429) {
            throw new RateLimitedException("rate limited (HTTP 429)", retryAfter(response));
        }
        if (status == 401 || status == 403) {
            throw new ProviderStatusException(status, "authentication failed (HTTP " + status
                    + ")\nhint: check SECPIPE_API_KEY or " + String.join(" or ", providerKeyVariables));
        }
        if (status == 402) {
            throw new ProviderStatusException(status, "out of credits (HTTP 402)" + errorMessage(response.body())
                    + "\nhint: add credits to the provider account, then re-run");
        }
        if (status < 200 || status >= 300) {
            throw new ProviderStatusException(status, "provider returned HTTP " + status
                    + errorMessage(response.body()));
        }
        JsonNode root;
        try {
            root = MAPPER.readTree(response.body());
        } catch (RuntimeException e) {
            throw new ProviderStatusException(status, "malformed provider response: " + e.getClass().getSimpleName());
        }
        JsonNode choice = root.path("choices").path(0);
        // OpenRouter can report an upstream failure inside an HTTP 200 body, at the top level or on the choice.
        JsonNode error = root.path("error").isObject() ? root.path("error") : choice.path("error");
        if (error.isObject()) {
            int code = error.path("code").asInt(0);
            throw new ProviderStatusException(code >= 400 && code < 600 ? code : 502, "provider error in an HTTP "
                    + status + " response" + errorMessage(response.body()));
        }
        JsonNode content = choice.path("message").path("content");
        String finish = choice.path("finish_reason").asString("");
        JsonNode usage = root.path("usage");
        if (!content.isString() || content.asString().isEmpty()) {
            if (finish.equals("length") || finish.equals("stop")) {
                // The model finished (or spent all of max_tokens thinking) without writing an answer. That is a bad
                // answer, not a provider outage: return it empty so the agent runner discards it and a fresh agent
                // tries again (and the tokens are counted). As an error it made the candidate "unavailable" with
                // no second try.
                return new RawCompletion("", usage.path("prompt_tokens").asLong(0),
                        usage.path("completion_tokens").asLong(0));
            }
            throw new ProviderStatusException(status, "malformed provider response: no choices[0].message.content"
                    + " text (finish_reason " + (finish.isEmpty() ? "absent" : finish) + ")");
        }
        return new RawCompletion(content.asString(), usage.path("prompt_tokens").asLong(0),
                usage.path("completion_tokens").asLong(0));
    }

    /** ": " plus the provider's {@code error.message}, if the body has one (cut to 200 characters), else "". */
    private static String errorMessage(String body) {
        try {
            JsonNode root = MAPPER.readTree(body);
            JsonNode error = root.path("error").isObject() ? root.path("error")
                    : root.path("choices").path(0).path("error");
            String message = error.path("message").asString("");
            return message.isBlank() ? "" : ": " + (message.length() > 200 ? message.substring(0, 200) : message);
        } catch (RuntimeException e) {
            return "";
        }
    }

    private static Optional<Duration> retryAfter(HttpResponse<String> response) {
        return response.headers().firstValue("Retry-After").flatMap(v -> {
            try {
                return Optional.of(Duration.ofSeconds(Long.parseLong(v.trim())));
            } catch (NumberFormatException e) {
                return Optional.empty();
            }
        });
    }
}
