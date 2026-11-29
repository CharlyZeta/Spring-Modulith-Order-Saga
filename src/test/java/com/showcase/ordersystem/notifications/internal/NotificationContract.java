package com.showcase.ordersystem.notifications.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.showcase.ordersystem.notifications.NotificationMessage;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** The wire contract both broker adapters must honour: identical JSON, ISO-8601 timestamp. */
final class NotificationContract {

    static final NotificationMessage SAMPLE = new NotificationMessage(
            "CUST-CONTRACT", "contract@test.com", "Order Confirmation", "Your order o-1 ...",
            Instant.parse("2026-11-28T12:00:00.123Z"));

    private NotificationContract() {}

    static void assertMatches(byte[] payload) throws Exception {
        JsonNode json = new ObjectMapper().readTree(payload);
        assertThat(json.size()).isEqualTo(5);
        assertThat(json.get("customerId").asText()).isEqualTo(SAMPLE.customerId());
        assertThat(json.get("recipientEmail").asText()).isEqualTo(SAMPLE.recipientEmail());
        assertThat(json.get("subject").asText()).isEqualTo(SAMPLE.subject());
        assertThat(json.get("body").asText()).isEqualTo(SAMPLE.body());
        assertThat(json.get("timestamp").isTextual()).as("ISO-8601 string, not epoch number").isTrue();
        assertThat(Instant.parse(json.get("timestamp").asText())).isEqualTo(SAMPLE.timestamp());
    }
}
