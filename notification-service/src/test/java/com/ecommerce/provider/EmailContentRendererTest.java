package com.ecommerce.provider;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ecommerce.dto.NotificationRequest;
import com.ecommerce.enums.NotificationChannel;
import com.ecommerce.enums.NotificationType;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;

@QuarkusTest
@TestProfile(EmailContentRendererTest.WithoutKafkaProfile.class)
class EmailContentRendererTest {

    public static class WithoutKafkaProfile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("quarkus.kafka.devservices.enabled", "false", "quarkus.http.test-port", "0");
        }
    }

    @Inject
    EmailContentRenderer renderer;

    private NotificationRequest request(NotificationType type, Map<String, Object> data) {
        return new NotificationRequest(
                type, NotificationChannel.EMAIL, "ana@example.com", "The subject", "The message", data);
    }

    @Test
    void orderCreated_showsTheCustomerTheOrderNumberAndTheAmountWithTwoDecimals() {
        String html = renderer.renderHtml(request(
                NotificationType.ORDER_CREATED,
                Map.of("customerName", "Ana", "orderId", 42, "totalAmount", new BigDecimal("430"))));

        assertTrue(html.startsWith("<!DOCTYPE html>"));
        assertTrue(html.contains("Hi <strong>Ana</strong>"));
        assertTrue(html.contains("#42"));
        assertTrue(html.contains("R$ 430.00"));
    }

    @Test
    void orderCreated_neverLetsCustomerTextInjectMarkup() {
        String html = renderer.renderHtml(request(
                NotificationType.ORDER_CREATED,
                Map.of("customerName", "<script>alert(1)</script>", "orderId", 1, "totalAmount", 10)));

        assertFalse(html.contains("<script>"));
        assertTrue(html.contains("&lt;script&gt;"));
    }

    @Test
    void orderStatus_cancelledIsRedAndSaysSo() {
        String html = renderer.renderHtml(
                request(NotificationType.ORDER_CANCELLED, Map.of("orderId", 7, "newStatus", "CANCELLED")));

        assertTrue(html.contains("Your order has been cancelled."));
        assertTrue(html.contains("#dc3545"));
        assertTrue(html.contains("#7"));
        assertTrue(html.contains("CANCELLED"));
    }

    @Test
    void orderStatus_shippedHasItsOwnColorAndMessage() {
        String html = renderer.renderHtml(
                request(NotificationType.ORDER_STATUS_CHANGED, Map.of("orderId", 7, "newStatus", "SHIPPED")));

        assertTrue(html.contains("Your order is on the way!"));
        assertTrue(html.contains("#ff9800"));
        assertTrue(html.contains("linear-gradient(135deg, #f093fb 0%, #f5576c 100%)"));
    }

    @Test
    void orderStatus_unknownStatusIsRejectedInsteadOfSendingABrokenEmail() {
        NotificationRequest invalid =
                request(NotificationType.ORDER_STATUS_CHANGED, Map.of("orderId", 7, "newStatus", "LOST"));

        assertThrows(IllegalArgumentException.class, () -> renderer.renderHtml(invalid));
    }

    @Test
    void otherTypes_useTheGenericLayoutWithTheSubjectAndMessage() {
        String html = renderer.renderHtml(request(NotificationType.ACCOUNT_ACTIVATION_LINK, null));

        assertTrue(html.contains("<h2>The subject</h2>"));
        assertTrue(html.contains("<p>The message</p>"));
    }
}
