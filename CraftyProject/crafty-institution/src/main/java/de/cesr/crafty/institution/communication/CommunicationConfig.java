package de.cesr.crafty.institution.communication;

import java.util.List;
import java.util.Set;

/** Directed communication network and bounded synchronous negotiation settings. */
public record CommunicationConfig(boolean enabled, int maxRounds, boolean stopIfUnchanged,
        boolean detectOscillation, int maxMessagesPerInstitutionPerRound, List<Connection> connections) {
    public CommunicationConfig {
        if (maxRounds < 1) throw new IllegalArgumentException("max_rounds must be at least 1");
        if (maxMessagesPerInstitutionPerRound < 0) throw new IllegalArgumentException("message limit cannot be negative");
        connections = List.copyOf(connections);
    }

    public static CommunicationConfig disabled() {
        return new CommunicationConfig(false, 1, true, true, 0, List.of());
    }

    public boolean allows(String sender, String recipient) {
        return !sender.equals(recipient) && connections.contains(new Connection(sender, recipient));
    }

    public void validateInstitutions(Set<String> ids) {
        for (Connection connection : connections) {
            if (!ids.contains(connection.from()) || !ids.contains(connection.to())) {
                throw new IllegalArgumentException("Unknown institution in connection: " + connection);
            }
        }
        if (connections.stream().distinct().count() != connections.size()) {
            throw new IllegalArgumentException("Duplicate communication connection");
        }
    }

    public record Connection(String from, String to) {
        public Connection {
            if (from == null || from.isBlank() || to == null || to.isBlank() || from.equals(to)) {
                throw new IllegalArgumentException("Communication connections require distinct institution IDs");
            }
        }
    }
}
