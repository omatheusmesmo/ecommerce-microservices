package com.ecommerce.provider;

import com.ecommerce.dto.NotificationRequest;
import com.ecommerce.enums.OrderStatus;
import io.quarkus.qute.CheckedTemplate;
import io.quarkus.qute.TemplateInstance;
import jakarta.enterprise.context.ApplicationScoped;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.Map;

/**
 * Renders the HTML body of notification emails from the Qute templates under {@code templates/email}.
 *
 * <p>Depends on {@link NotificationRequest} for the payload. Values are HTML-escaped by Qute, so customer
 * supplied text cannot inject markup into the message.
 */
@ApplicationScoped
public class EmailContentRenderer {

    @CheckedTemplate(basePath = "email")
    static class Templates {

        static native TemplateInstance orderCreated(String customerName, String orderId, String totalAmount);

        static native TemplateInstance orderStatus(
                String gradient, String color, String emoji, String statusMessage, String orderId, String status);

        static native TemplateInstance generic(String subject, String message);
    }

    /**
     * Renders the HTML body for the given request according to its notification type.
     */
    public String renderHtml(NotificationRequest request) {
        return switch (request.type()) {
            case ORDER_CREATED -> renderOrderCreated(request);
            case ORDER_STATUS_CHANGED, ORDER_DELIVERED, ORDER_CANCELLED -> renderOrderStatus(request);
            default -> Templates.generic(request.subject(), request.message()).render();
        };
    }

    private String renderOrderCreated(NotificationRequest request) {
        Map<String, Object> data = dataOf(request);
        return Templates.orderCreated(
                        text(data, "customerName"), orderNumber(data), formatAmount(amount(data, "totalAmount")))
                .render();
    }

    private String renderOrderStatus(NotificationRequest request) {
        Map<String, Object> data = dataOf(request);
        String statusName = text(data, "newStatus");
        OrderStatus status = OrderStatus.valueOf(statusName);
        return Templates.orderStatus(
                        gradientFor(status),
                        colorFor(status),
                        emojiFor(status),
                        messageFor(status),
                        orderNumber(data),
                        statusName)
                .render();
    }

    private Map<String, Object> dataOf(NotificationRequest request) {
        return request.data() != null ? request.data() : Map.of();
    }

    private String orderNumber(Map<String, Object> data) {
        return data.get("orderId") instanceof Number number ? String.valueOf(number.longValue()) : "";
    }

    private String text(Map<String, Object> data, String key) {
        Object value = data.get(key);
        return value != null ? String.valueOf(value) : "";
    }

    private BigDecimal amount(Map<String, Object> data, String key) {
        Object value = data.get(key);
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        return BigDecimal.ZERO;
    }

    private String formatAmount(BigDecimal amount) {
        return String.format(Locale.ROOT, "%.2f", amount);
    }

    private String emojiFor(OrderStatus status) {
        return switch (status) {
            case CONFIRMED -> "✅";
            case SHIPPED -> "🚚";
            case DELIVERED -> "📦";
            case CANCELLED -> "❌";
            default -> "📋";
        };
    }

    private String messageFor(OrderStatus status) {
        return switch (status) {
            case CONFIRMED -> "Your order has been confirmed and is being prepared!";
            case SHIPPED -> "Your order is on the way!";
            case DELIVERED -> "Your order has been delivered successfully!";
            case CANCELLED -> "Your order has been cancelled.";
            default -> "Your order status has been updated.";
        };
    }

    private String colorFor(OrderStatus status) {
        return switch (status) {
            case CONFIRMED, DELIVERED -> "#28a745";
            case SHIPPED -> "#ff9800";
            case CANCELLED -> "#dc3545";
            default -> "#007bff";
        };
    }

    private String gradientFor(OrderStatus status) {
        return switch (status) {
            case CONFIRMED, DELIVERED -> "linear-gradient(135deg, #667eea 0%, #764ba2 100%)";
            case SHIPPED -> "linear-gradient(135deg, #f093fb 0%, #f5576c 100%)";
            case CANCELLED -> "linear-gradient(135deg, #fa709a 0%, #fee140 100%)";
            default -> "linear-gradient(135deg, #4facfe 0%, #00f2fe 100%)";
        };
    }
}
