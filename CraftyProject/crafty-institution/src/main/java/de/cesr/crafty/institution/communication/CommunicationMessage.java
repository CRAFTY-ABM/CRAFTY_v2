package de.cesr.crafty.institution.communication;

public record CommunicationMessage(String id, String sender, String recipient, MessageType type,
        String content, int year, int round, String relatedPolicyId, String inReplyTo, String status) { }
