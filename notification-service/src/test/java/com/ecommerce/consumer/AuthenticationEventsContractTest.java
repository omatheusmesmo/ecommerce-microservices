package com.ecommerce.consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;

import au.com.dius.pact.consumer.MessagePactBuilder;
import au.com.dius.pact.consumer.dsl.PactDslJsonBody;
import au.com.dius.pact.consumer.junit5.PactConsumerTestExt;
import au.com.dius.pact.consumer.junit5.PactTestFor;
import au.com.dius.pact.consumer.junit5.ProviderType;
import au.com.dius.pact.core.model.PactSpecVersion;
import au.com.dius.pact.core.model.V4Interaction;
import au.com.dius.pact.core.model.V4Pact;
import au.com.dius.pact.core.model.annotations.Pact;
import com.ecommerce.enums.ActionType;
import com.ecommerce.service.NotificationService;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the notification-service expects of the events the authentication-service sends on
 * {@code authentication-email}. The consumer tells the two apart by the presence of a
 * {@code url}, so the confirmation event must not carry one. The pact is written to
 * {@code contracts/pacts} and verified against the authentication-service in its build.
 */
@ExtendWith(PactConsumerTestExt.class)
@PactTestFor(
        providerName = "authentication-service",
        providerType = ProviderType.ASYNCH,
        pactVersion = PactSpecVersion.V4)
class AuthenticationEventsContractTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String ACTIONS = "ACTIVATE|RESET";

    @Pact(consumer = "notification-service", provider = "authentication-service")
    V4Pact tokenUrl(MessagePactBuilder builder) {
        PactDslJsonBody body = new PactDslJsonBody()
                .integerType("userId", 7L)
                .stringType("email", "ana@example.com")
                .stringMatcher("actionType", ACTIONS, "ACTIVATE")
                .stringType("url", "https://shop.example.com/activate?token=abc123");
        return builder.expectsToReceive("an authentication link event")
                .withContent(body)
                .toPact(V4Pact.class);
    }

    @Pact(consumer = "notification-service", provider = "authentication-service")
    V4Pact tokenConfirmation(MessagePactBuilder builder) {
        PactDslJsonBody body = new PactDslJsonBody()
                .integerType("userId", 7L)
                .stringType("email", "ana@example.com")
                .stringMatcher("actionType", ACTIONS, "RESET");
        return builder.expectsToReceive("an authentication confirmation event")
                .withContent(body)
                .toPact(V4Pact.class);
    }

    @Test
    @PactTestFor(pactMethod = "tokenUrl")
    void anAuthenticationLinkEvent_sendsTheLinkToTheUser(List<V4Interaction.AsynchronousMessage> messages) {
        RecordingNotifications notifications = consume(messages.get(0));

        assertEquals(
                List.of("link:7:ana@example.com:ACTIVATE:https://shop.example.com/activate?token=abc123"),
                notifications.calls);
    }

    @Test
    @PactTestFor(pactMethod = "tokenConfirmation")
    void anAuthenticationConfirmationEvent_confirmsTheActionToTheUser(
            List<V4Interaction.AsynchronousMessage> messages) {
        RecordingNotifications notifications = consume(messages.get(0));

        assertEquals(List.of("confirmation:7:ana@example.com:RESET"), notifications.calls);
    }

    private static RecordingNotifications consume(V4Interaction.AsynchronousMessage interaction) {
        RecordingNotifications notifications = new RecordingNotifications();
        AuthenticationEventConsumer consumer = new AuthenticationEventConsumer();
        consumer.notificationService = notifications;
        consumer.objectMapper = MAPPER;
        consumer.onAuthenticationEvent(interaction.contentsAsString());
        return notifications;
    }

    private static final class RecordingNotifications extends NotificationService {
        private final List<String> calls = new ArrayList<>();

        @Override
        public void notifyAuthenticationLink(Long userId, String email, ActionType actionType, String url) {
            calls.add("link:" + userId + ":" + email + ":" + actionType + ":" + url);
        }

        @Override
        public void notifyAuthenticationConfirmation(Long userId, String email, ActionType actionType) {
            calls.add("confirmation:" + userId + ":" + email + ":" + actionType);
        }
    }
}
