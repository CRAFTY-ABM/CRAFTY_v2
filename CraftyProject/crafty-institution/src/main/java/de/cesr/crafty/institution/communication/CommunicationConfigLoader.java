package de.cesr.crafty.institution.communication;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import de.cesr.crafty.institution.config.Identifiers;

public final class CommunicationConfigLoader {
    private CommunicationConfigLoader() { }

    public static CommunicationConfig load(Path file, Set<String> institutionIds) throws IOException {
        if (!Files.exists(file)) return CommunicationConfig.disabled();
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        Object root;
        try (var input = Files.newInputStream(file)) {
            root = new Yaml(new SafeConstructor(options)).load(input);
        }
        Map<?, ?> top = map(root, "communication YAML root");
        Map<?, ?> settings = map(top.get("communication"), "communication");
        boolean enabled = bool(settings.get("enabled"), "enabled", false);
        if (!enabled) return CommunicationConfig.disabled();
        Map<?, ?> negotiation = map(settings.get("negotiation"), "negotiation");
        Map<?, ?> convergence = map(negotiation.get("convergence"), "convergence");
        if (!"policy_values_only".equals(convergence.get("compare"))) {
            throw new IllegalArgumentException("convergence.compare must be policy_values_only");
        }
        if (!"last_completed_round".equals(negotiation.get("on_nonconvergence"))) {
            throw new IllegalArgumentException("on_nonconvergence must be last_completed_round");
        }
        Object rawConnections = settings.get("connections");
        if (!(rawConnections instanceof List<?> list)) throw new IllegalArgumentException("connections must be a list");
        List<CommunicationConfig.Connection> connections = new ArrayList<>();
        for (Object item : list) {
            Map<?, ?> connection = map(item, "connection");
            connections.add(new CommunicationConfig.Connection(
                    Identifiers.normalize(string(connection.get("from"), "from")),
                    Identifiers.normalize(string(connection.get("to"), "to"))));
        }
        CommunicationConfig config = new CommunicationConfig(true,
                integer(negotiation.get("max_rounds"), "max_rounds"),
                bool(convergence.get("stop_if_unchanged"), "stop_if_unchanged", true),
                bool(convergence.get("detect_oscillation"), "detect_oscillation", true),
                integer(negotiation.get("max_messages_per_institution_per_round"), "message limit"), connections);
        config.validateInstitutions(institutionIds);
        return config;
    }

    private static Map<?, ?> map(Object value, String field) {
        if (value instanceof Map<?, ?> map) return map;
        throw new IllegalArgumentException(field + " must be a map");
    }

    private static String string(Object value, String field) {
        if (value instanceof String text && !text.isBlank()) return text;
        throw new IllegalArgumentException(field + " must be a nonempty string");
    }

    private static int integer(Object value, String field) {
        if (value instanceof Number number && number.doubleValue() == Math.rint(number.doubleValue())) {
            return number.intValue();
        }
        throw new IllegalArgumentException(field + " must be an integer");
    }

    private static boolean bool(Object value, String field, boolean fallback) {
        if (value == null) return fallback;
        if (value instanceof Boolean flag) return flag;
        throw new IllegalArgumentException(field + " must be true or false");
    }
}
