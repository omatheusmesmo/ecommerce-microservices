package com.ecommerce.gateway;

import com.ecommerce.command.ProcessPaymentCommand;
import com.ecommerce.entity.PaymentMethod;
import com.ecommerce.gateway.abacatepay.AbacatePayClient;
import com.ecommerce.gateway.abacatepay.ChargeResponse;
import com.ecommerce.gateway.abacatepay.CreateChargeRequest;
import jakarta.ws.rs.WebApplicationException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import org.jboss.logging.Logger;

/**
 * Charges an order with a Pix created at AbacatePay. The charge is created pending: the customer
 * pays it later and AbacatePay tells us through the webhook. The order id is sent as the external
 * id, so a command repeated after a lost reply asks for the same charge instead of a second one.
 *
 * <p>A 400 means AbacatePay refused the charge, which is a decline. Anything else, such as a bad
 * key, a schema error or the service being down, says nothing about the customer and is thrown.
 */
public class AbacatePayGateway implements PaymentGateway {

    private static final Logger LOG = Logger.getLogger(AbacatePayGateway.class);
    private static final String CURRENCY = "BRL";
    private static final long MINIMUM_CENTS = 100;

    private final AbacatePayClient client;
    private final String authorization;
    private final Duration pixExpiresIn;
    private final Clock clock;

    public AbacatePayGateway(AbacatePayClient client, String apiKey, Duration pixExpiresIn, Clock clock) {
        this.client = client;
        this.authorization = "Bearer " + apiKey;
        this.pixExpiresIn = pixExpiresIn;
        this.clock = clock;
    }

    @Override
    public ChargeResult charge(ProcessPaymentCommand command) {
        if (!CURRENCY.equals(command.currency())) {
            return new ChargeResult.Declined("Only BRL is supported");
        }
        long cents;
        try {
            cents = command.amount().movePointRight(2).longValueExact();
        } catch (ArithmeticException | NullPointerException e) {
            return new ChargeResult.Declined("Invalid amount or currency");
        }
        if (cents < MINIMUM_CENTS) {
            return new ChargeResult.Declined("Amount below the minimum of R$ 1.00");
        }

        if (command.paymentMethod() == PaymentMethod.CARD) {
            return new ChargeResult.AwaitingCard();
        }
        CreateChargeRequest request = CreateChargeRequest.pix(
                cents, pixExpiresIn.toSeconds(), "Order " + command.orderId(), String.valueOf(command.orderId()));
        ChargeResponse response;
        try {
            response = client.create(authorization, request);
        } catch (WebApplicationException e) {
            if (e.getResponse().getStatus() == 400) {
                LOG.warnf("AbacatePay refused the charge for order %d", command.orderId());
                return new ChargeResult.Declined("The payment gateway refused the charge");
            }
            throw e;
        }
        return toPending(command.orderId(), response);
    }

    /**
     * Charges the card the customer entered. A 400 is a refusal by the bank and a 422 a payer
     * AbacatePay did not accept, such as an invalid tax id, and both let the customer try again.
     * Anything else, a timeout above all, is thrown: it does not say whether the card was charged.
     */
    @Override
    public ChargeResult chargeCard(long orderId, BigDecimal amount, String currency, CardPayment card) {
        long cents;
        try {
            cents = toCents(amount, currency);
        } catch (ArithmeticException | NullPointerException | IllegalArgumentException e) {
            return new ChargeResult.Declined("Invalid amount or currency");
        }
        if (cents < MINIMUM_CENTS) {
            return new ChargeResult.Declined("Amount below the minimum of R$ 1.00");
        }
        CardPayment.Payer payer = card.payer();
        CreateChargeRequest request = CreateChargeRequest.card(
                cents,
                card.cardToken(),
                new CreateChargeRequest.Payer(payer.name(), payer.email(), payer.taxId(), payer.cellphone()),
                card.installments(),
                String.valueOf(orderId));
        ChargeResponse response;
        try {
            response = client.create(authorization, request);
        } catch (WebApplicationException e) {
            int status = e.getResponse().getStatus();
            if (status == 400 || status == 422) {
                LOG.warnf("AbacatePay refused the card for order %d with %d", orderId, status);
                return new ChargeResult.Declined("The card was declined");
            }
            throw e;
        }
        ChargeResponse.Charge charge = response == null ? null : response.data();
        if (charge == null || charge.id() == null || charge.status() == null) {
            throw new IllegalStateException("AbacatePay answered without a card charge for order " + orderId);
        }
        return switch (charge.status()) {
            case "APPROVED", "PAID" -> new ChargeResult.Approved();
            case "PENDING" -> new ChargeResult.Pending(charge.id(), null, null, null);
            default -> new ChargeResult.Declined("The card was declined");
        };
    }

    private long toCents(BigDecimal amount, String currency) {
        if (!CURRENCY.equals(currency)) {
            throw new IllegalArgumentException("Only BRL is supported");
        }
        return amount.movePointRight(2).longValueExact();
    }

    private ChargeResult toPending(long orderId, ChargeResponse response) {
        ChargeResponse.Charge charge = response == null ? null : response.data();
        if (charge == null || charge.id() == null || charge.brCode() == null) {
            throw new IllegalStateException("AbacatePay answered without a charge for order " + orderId);
        }
        return new ChargeResult.Pending(charge.id(), charge.brCode(), charge.brCodeBase64(), expiryOf(charge));
    }

    private LocalDateTime expiryOf(ChargeResponse.Charge charge) {
        if (charge.expiresAt() == null) {
            return LocalDateTime.now(clock).plus(pixExpiresIn);
        }
        return OffsetDateTime.parse(charge.expiresAt())
                .atZoneSameInstant(ZoneId.systemDefault())
                .toLocalDateTime();
    }
}
