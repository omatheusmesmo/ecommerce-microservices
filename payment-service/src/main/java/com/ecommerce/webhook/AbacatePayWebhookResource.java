package com.ecommerce.webhook;

import com.ecommerce.service.PixSettlementService;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.jboss.logging.Logger;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Receives the events AbacatePay sends when a charge changes. This is the only public route of the
 * service, so nothing is read before the secret and the signature check out. AbacatePay does not
 * retry a 4xx, and retries a 5xx, so a request that is not authentic gets 401 and a service that
 * is not configured to check it gets 503.
 */
@Path("/webhooks/abacatepay")
public class AbacatePayWebhookResource {

    static final String PAYMENT_COMPLETED = "transparent.completed";
    private static final Logger LOG = Logger.getLogger(AbacatePayWebhookResource.class);

    @Inject
    AbacatePayWebhookVerifier verifier;

    @Inject
    PixSettlementService settlement;

    @Inject
    ObjectMapper objectMapper;

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    public Response receive(
            byte[] rawBody,
            @HeaderParam("X-Webhook-Secret") String headerSecret,
            @QueryParam("webhookSecret") String querySecret,
            @HeaderParam("X-Webhook-Signature") String signature) {
        if (!verifier.isConfigured()) {
            LOG.error("AbacatePay webhook received but the secret or the signature key is not configured");
            return Response.status(Response.Status.SERVICE_UNAVAILABLE).build();
        }
        String secret = headerSecret != null ? headerSecret : querySecret;
        if (!verifier.isAuthentic(rawBody, secret, signature)) {
            LOG.warn("AbacatePay webhook rejected: bad secret or signature");
            return Response.status(Response.Status.UNAUTHORIZED).build();
        }

        JsonNode event;
        try {
            event = objectMapper.readTree(rawBody);
        } catch (JacksonException e) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        String eventId = event.path("id").asText(null);
        String type = event.path("event").asText("");
        if (PAYMENT_COMPLETED.equals(type)) {
            String chargeId = event.path("data").path("transparent").path("id").asText(null);
            if (eventId == null || chargeId == null) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
            String orderId = event.path("data")
                    .path("transparent")
                    .path("metadata")
                    .path("orderId")
                    .asText(null);
            settlement.confirmPaid(eventId, chargeId, orderId);
        } else {
            LOG.debugf("Ignoring AbacatePay event %s", type);
        }
        return Response.ok().build();
    }
}
