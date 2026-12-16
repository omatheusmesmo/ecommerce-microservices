package com.ecommerce.contract;

import au.com.dius.pact.provider.MessageAndMetadata;
import au.com.dius.pact.provider.PactVerifyProvider;
import au.com.dius.pact.provider.junit5.MessageTestTarget;
import au.com.dius.pact.provider.junit5.PactVerificationContext;
import au.com.dius.pact.provider.junit5.PactVerificationInvocationContextProvider;
import au.com.dius.pact.provider.junitsupport.Consumer;
import au.com.dius.pact.provider.junitsupport.Provider;
import au.com.dius.pact.provider.junitsupport.loader.PactFolder;
import com.ecommerce.command.ConfirmStockReservationCommand;
import com.ecommerce.command.ReleaseStockCommand;
import com.ecommerce.command.ReserveStockCommand;
import com.ecommerce.outbox.OrderCommandPublisher;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.api.extension.ExtendWith;
import tools.jackson.databind.json.JsonMapper;

/**
 * Verifies the stock commands this service sends through the outbox against what the
 * product-service expects of them, as recorded in {@code contracts/pacts}. The {@code eventType}
 * header is the one the outbox router puts on the Kafka record, taken from the publisher.
 */
@Provider("order-service")
@Consumer("product-service")
@PactFolder("../contracts/pacts")
class StockCommandsContractVerificationTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @BeforeEach
    void useThisClassAsTheSourceOfMessages(PactVerificationContext context) {
        context.setTarget(new MessageTestTarget(List.of("com.ecommerce.contract")));
    }

    @TestTemplate
    @ExtendWith(PactVerificationInvocationContextProvider.class)
    void theCommandsMatchWhatTheProductServiceExpects(PactVerificationContext context) {
        context.verifyInteraction();
    }

    @PactVerifyProvider("a reserve stock command")
    MessageAndMetadata reserveStock() {
        return message(
                OrderCommandPublisher.RESERVE_STOCK,
                new ReserveStockCommand(42L, List.of(new ReserveStockCommand.Item("507f1f77bcf86cd799439011", 2))));
    }

    @PactVerifyProvider("a confirm stock reservation command")
    MessageAndMetadata confirmStockReservation() {
        return message(OrderCommandPublisher.CONFIRM_STOCK_RESERVATION, new ConfirmStockReservationCommand(42L));
    }

    @PactVerifyProvider("a release stock command")
    MessageAndMetadata releaseStock() {
        return message(OrderCommandPublisher.RELEASE_STOCK, new ReleaseStockCommand(42L));
    }

    private static MessageAndMetadata message(String eventType, Object command) {
        return new MessageAndMetadata(
                MAPPER.writeValueAsString(command).getBytes(StandardCharsets.UTF_8), Map.of("eventType", eventType));
    }
}
