package com.ecommerce.mcp.tool;

import com.ecommerce.mcp.client.OrderClient;
import com.ecommerce.mcp.client.ProductClient;
import com.ecommerce.mcp.dto.AddressView;
import com.ecommerce.mcp.dto.CreateOrderBody;
import com.ecommerce.mcp.dto.MoneyView;
import com.ecommerce.mcp.dto.OrderItemBody;
import com.ecommerce.mcp.dto.OrderLine;
import com.ecommerce.mcp.dto.OrderView;
import com.ecommerce.mcp.dto.ProductView;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.math.BigDecimal;
import java.util.List;
import org.eclipse.microprofile.rest.client.inject.RestClient;

/**
 * MCP tools that place, read and cancel orders. The prices of an order come from the catalog and
 * never from the caller, and the roles of the caller are enforced by the order-service itself.
 */
@Singleton
public class OrderTools {

    private static final String ORDER_SERVICE = "The order service";

    private final OrderClient orders;
    private final ProductClient products;

    @Inject
    public OrderTools(@RestClient OrderClient orders, @RestClient ProductClient products) {
        this.orders = orders;
        this.products = products;
    }

    @Tool(
            name = "create_order",
            description = "Places an order for products of the catalog. Names and prices are read from the catalog. "
                    + "The order starts PENDING and is confirmed or cancelled once payment and stock are settled. "
                    + "While it waits for payment, get_order returns payment: for a Pix the code to copy and the QR code, "
                    + "for a card the link of the page where the customer enters the card. "
                    + "Pass the same idempotencyKey when retrying so the order is not created twice",
            annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, openWorldHint = false))
    OrderView createOrder(
            @ToolArg(description = "Full name of the customer, from 3 to 100 characters") String customerName,
            @ToolArg(description = "Email of the customer") String customerEmail,
            @ToolArg(description = "The products to buy, each with a productId and a quantity of at least 1")
                    List<OrderLine> items,
            @ToolArg(description = "Where to ship the order") AddressView shippingAddress,
            @ToolArg(description = "Shipping cost in BRL, zero when omitted", required = false) BigDecimal shippingCost,
            @ToolArg(description = "A unique key that makes retries safe", required = false) String idempotencyKey,
            @ToolArg(description = "How the customer pays: PIX, the default, or CARD", required = false)
                    String paymentMethod) {
        if (paymentMethod != null && !paymentMethod.matches("(?i)PIX|CARD")) {
            throw new ToolCallException("The payment method must be PIX or CARD");
        }
        if (items == null || items.isEmpty()) {
            throw new ToolCallException("An order needs at least one item");
        }
        List<OrderItemBody> lines = items.stream().map(this::toOrderItem).toList();
        CreateOrderBody order = new CreateOrderBody(
                customerName,
                customerEmail,
                lines,
                new MoneyView(shippingCost == null ? BigDecimal.ZERO : shippingCost, "BRL"),
                shippingAddress,
                null,
                paymentMethod);
        return DownstreamErrors.call(ORDER_SERVICE, () -> orders.create(order, idempotencyKey));
    }

    @Tool(
            name = "get_order",
            description = "Returns an order with its items and its current status",
            annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    OrderView getOrder(@ToolArg(description = "The order id") long orderId) {
        return DownstreamErrors.call("The order", () -> orders.findById(orderId));
    }

    @Tool(
            name = "cancel_order",
            description = "Cancels an order that has not shipped yet and releases its reserved stock",
            annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, openWorldHint = false))
    OrderView cancelOrder(@ToolArg(description = "The order id") long orderId) {
        return DownstreamErrors.call("The order", () -> orders.cancel(orderId));
    }

    private OrderItemBody toOrderItem(OrderLine line) {
        if (line.quantity() < 1) {
            throw new ToolCallException("The quantity of product " + line.productId() + " must be at least 1");
        }
        ProductView product =
                DownstreamErrors.call("Product " + line.productId(), () -> products.findById(line.productId()));
        if (!Boolean.TRUE.equals(product.active())) {
            throw new ToolCallException("Product " + line.productId() + " is not available for sale");
        }
        return new OrderItemBody(product.id(), product.name(), line.quantity(), product.price());
    }
}
