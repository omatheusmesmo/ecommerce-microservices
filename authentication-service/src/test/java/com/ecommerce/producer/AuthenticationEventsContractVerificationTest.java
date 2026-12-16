package com.ecommerce.producer;

import au.com.dius.pact.provider.MessageAndMetadata;
import au.com.dius.pact.provider.PactVerifyProvider;
import au.com.dius.pact.provider.junit5.MessageTestTarget;
import au.com.dius.pact.provider.junit5.PactVerificationContext;
import au.com.dius.pact.provider.junit5.PactVerificationInvocationContextProvider;
import au.com.dius.pact.provider.junitsupport.Provider;
import au.com.dius.pact.provider.junitsupport.loader.PactFolder;
import com.ecommerce.entity.ActionType;
import com.ecommerce.event.TokenConfirmationEvent;
import com.ecommerce.event.TokenUrlEvent;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import org.eclipse.microprofile.reactive.messaging.Emitter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.api.extension.ExtendWith;
import tools.jackson.databind.json.JsonMapper;

/**
 * Verifies the events this service puts on {@code authentication-email} against what the
 * notification-service reads of them, as recorded in {@code contracts/pacts}. The real
 * {@link EmailProducer} runs with an emitter that keeps the event it is given, and the event is
 * written as JSON the way the channel's serializer does. It lives in this package because the
 * producer's emitter field is package private.
 */
@Provider("authentication-service")
@au.com.dius.pact.provider.junitsupport.Consumer("notification-service")
@PactFolder("../contracts/pacts")
class AuthenticationEventsContractVerificationTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @BeforeEach
    void useThisClassAsTheSourceOfMessages(PactVerificationContext context) {
        context.setTarget(new MessageTestTarget(List.of("com.ecommerce.producer")));
    }

    @TestTemplate
    @ExtendWith(PactVerificationInvocationContextProvider.class)
    void theEventsMatchWhatTheNotificationServiceExpects(PactVerificationContext context) {
        context.verifyInteraction();
    }

    @PactVerifyProvider("an authentication link event")
    MessageAndMetadata authenticationLink() {
        return sent(producer -> producer.onTokenUrl(new TokenUrlEvent(
                7L, "ana@example.com", ActionType.ACTIVATE, "https://shop.example.com/activate?token=abc123")));
    }

    @PactVerifyProvider("an authentication confirmation event")
    MessageAndMetadata authenticationConfirmation() {
        return sent(producer ->
                producer.onTokenConfirmation(new TokenConfirmationEvent(7L, "ana@example.com", ActionType.RESET)));
    }

    private static MessageAndMetadata sent(Consumer<EmailProducer> action) {
        Object[] captured = new Object[1];
        EmailProducer producer = new EmailProducer();
        producer.emailEmitter = (Emitter<Object>) Proxy.newProxyInstance(
                Emitter.class.getClassLoader(), new Class<?>[] {Emitter.class}, (proxy, method, args) -> {
                    if (method.getName().equals("send")) {
                        captured[0] = args[0];
                        return method.getReturnType() == CompletableFuture.class
                                ? CompletableFuture.completedFuture(null)
                                : null;
                    }
                    return null;
                });
        action.accept(producer);
        return new MessageAndMetadata(
                MAPPER.writeValueAsString(captured[0]).getBytes(StandardCharsets.UTF_8), Map.of());
    }
}
