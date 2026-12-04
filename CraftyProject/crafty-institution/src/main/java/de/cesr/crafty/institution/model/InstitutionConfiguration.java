package de.cesr.crafty.institution.model;

import de.cesr.crafty.institution.config.Identifiers;
import de.cesr.crafty.institution.communication.CommunicationConfig;

import java.util.LinkedHashMap;
import java.util.Map;

public record InstitutionConfiguration(int schemaVersion, Map<String, TargetDefinition> targets,
		Map<String, InstitutionDefinition> institutions, CommunicationConfig communication) {
	public InstitutionConfiguration(int schemaVersion, Map<String, TargetDefinition> targets,
			Map<String, InstitutionDefinition> institutions) {
		this(schemaVersion, targets, institutions, CommunicationConfig.disabled());
	}
	public InstitutionConfiguration {
		if (schemaVersion != 1) {
			throw new IllegalArgumentException("Unsupported institution schema version: " + schemaVersion);
		}
		targets = immutableNormalizedCopy(targets);
		institutions = immutableNormalizedCopy(institutions);
		communication = communication == null ? CommunicationConfig.disabled() : communication;
		communication.validateInstitutions(institutions.keySet());
	}

	private static <T> Map<String, T> immutableNormalizedCopy(Map<String, T> source) {
		Map<String, T> copy = new LinkedHashMap<>();
		source.forEach((key, value) -> copy.put(Identifiers.normalize(key), value));
		return Map.copyOf(copy);
	}
}
