package com.ecommerce.payment;

import com.ecommerce.entity.Payment;
import com.ecommerce.service.CardResult;
import com.ecommerce.service.PaymentService;
import io.quarkus.runtime.annotations.RegisterForReflection;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Optional;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * The page where a customer pays an order with a card, and the two calls it makes. The link is the
 * credential: it holds a random token that only the order's owner sees, because the order-service
 * shows it in the order. So the page tells the browser not to keep or pass on the link, and the
 * routes stay out of the access log and the traces.
 *
 * <p>The card itself never reaches this service. {@code abacatepay.js} shows the card fields in an
 * iframe of AbacatePay and hands the browser a single-use token, which is all that is posted here.
 */
@Path("/pay/{token}")
public class CardPaymentResource {

    private static final String PAGE = "/payment/pay.html";
    private static final String CONTENT_SECURITY_POLICY =
            "default-src 'none'; script-src 'self' https://abacatepay.com;"
                    + " style-src 'self'; img-src 'self' data: https:; connect-src 'self';"
                    + " frame-src https://abacatepay.com https://*.abacatepay.com; base-uri 'none'; form-action 'none';"
                    + " frame-ancestors 'none'";

    private final PaymentService paymentService;
    private final String publicKey;

    @Inject
    public CardPaymentResource(
            PaymentService paymentService,
            @ConfigProperty(name = "payment.abacatepay.public-key") Optional<String> publicKey) {
        this.paymentService = paymentService;
        this.publicKey = publicKey.orElse("");
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public Response page(@PathParam("token") String token) throws IOException {
        try (InputStream page = getClass().getResourceAsStream(PAGE)) {
            return Response.ok(new String(page.readAllBytes(), StandardCharsets.UTF_8))
                    .header("Content-Security-Policy", CONTENT_SECURITY_POLICY)
                    .header("Referrer-Policy", "no-referrer")
                    .header("Cache-Control", "no-store")
                    .header("X-Content-Type-Options", "nosniff")
                    .build();
        }
    }

    @GET
    @Path("/info")
    @Produces(MediaType.APPLICATION_JSON)
    public Response info(@PathParam("token") String token) {
        if (publicKey.isBlank()) {
            return noStore(Response.status(Response.Status.SERVICE_UNAVAILABLE)).build();
        }
        return paymentService
                .openCardPayment(token)
                .map(payment -> noStore(Response.ok(CardPaymentInfo.of(payment, publicKey)))
                        .build())
                .orElseGet(() ->
                        noStore(Response.status(Response.Status.NOT_FOUND)).build());
    }

    @POST
    @Path("/card")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public Response pay(@PathParam("token") String token, @Valid CardPaymentRequest request) {
        Optional<Payment> open = paymentService.openCardPayment(token);
        if (open.isEmpty()) {
            return noStore(Response.status(Response.Status.NOT_FOUND)).build();
        }
        if (!hasInstallmentsAbove(open.get().amount, request.installments())) {
            return noStore(Response.status(Response.Status.BAD_REQUEST)
                            .entity(new CardPaymentAnswer("INSTALLMENT_TOO_SMALL")))
                    .build();
        }
        CardResult result = paymentService.payByCard(token, request.toCardPayment());
        Response.Status status = result == CardResult.CLOSED ? Response.Status.CONFLICT : Response.Status.OK;
        return noStore(Response.status(status).entity(new CardPaymentAnswer(result.name())))
                .build();
    }

    private static boolean hasInstallmentsAbove(BigDecimal amount, int installments) {
        return amount.divide(BigDecimal.valueOf(installments), 2, java.math.RoundingMode.DOWN)
                        .compareTo(new BigDecimal("10.00"))
                >= 0;
    }

    private static Response.ResponseBuilder noStore(Response.ResponseBuilder builder) {
        return builder.header("Cache-Control", "no-store").header("Referrer-Policy", "no-referrer");
    }

    /** What the page needs to mount the card fields and show the total. */
    @RegisterForReflection
    public record CardPaymentInfo(
            BigDecimal amount,
            long amountInCents,
            String currency,
            String publicKey,
            LocalDateTime expiresAt,
            int maxInstallments) {

        static CardPaymentInfo of(Payment payment, String publicKey) {
            long cents = payment.amount.movePointRight(2).longValue();
            int installments = (int) Math.max(1, Math.min(12, cents / 1000));
            return new CardPaymentInfo(
                    payment.amount, cents, payment.currency, publicKey, payment.expiresAt, installments);
        }
    }

    @RegisterForReflection
    public record CardPaymentAnswer(String status) {}
}
