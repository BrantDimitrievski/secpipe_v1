package ca.carleton.secpipe.llm.openai;

import ca.carleton.secpipe.contracts.agent.AgentRole;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Key lookup and default-model helpers shared by the two factories. Never stores a key value. */
final class OpenAiCompatibleSupport {

    private OpenAiCompatibleSupport() { }

    static Map<AgentRole, String> defaults(String strong, String standard) {
        Map<AgentRole, String> m = new EnumMap<>(AgentRole.class);
        for (AgentRole role : AgentRole.values()) {
            m.put(role, role.strongByDefault() ? strong : standard);
        }
        return Map.copyOf(m);
    }

    /** First non-blank of SECPIPE_API_KEY, the provider variables in order, SECPIPE_LLM_KEY. */
    static Optional<String> key(Map<String, String> env, List<String> providerVariables) {
        List<String> names = new ArrayList<>();
        names.add("SECPIPE_API_KEY");
        names.addAll(providerVariables);
        names.add("SECPIPE_LLM_KEY");
        for (String name : names) {
            String v = env.get(name);
            if (v != null && !v.isBlank()) {
                return Optional.of(v);
            }
        }
        return Optional.empty();
    }

    static Optional<String> keyProbe(Map<String, String> env, String providerVariable, String provider) {
        return key(env, List.of(providerVariable)).isPresent() ? Optional.empty()
                : Optional.of("no API key for " + provider + "\nhint: set SECPIPE_API_KEY or " + providerVariable);
    }
}
