package com.ecommerce.mcp.tool;

import com.ecommerce.mcp.client.AuthClient;
import com.ecommerce.mcp.client.OrderClient;
import com.ecommerce.mcp.client.ProductClient;
import com.ecommerce.mcp.dto.AddressView;
import com.ecommerce.mcp.dto.CreateOrderBody;
import com.ecommerce.mcp.dto.MoneyView;
import com.ecommerce.mcp.dto.OrderItemBody;
import com.ecommerce.mcp.dto.OrderLine;
import com.ecommerce.mcp.dto.OrderView;
import com.ecommerce.mcp.dto.ProductView;
import com.ecommerce.mcp.dto.ProfileView;
import com.ecommerce.mcp.dto.SavedAddressView;
import com.ecommerce.mcp.security.Audited;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.eclipse.microprofile.rest.client.inject.RestClient;

/**
 * MCP tools that place, read and cancel orders. The prices of an order come from the catalog and
 * never from the caller, and the roles of the caller are enforced by the order-service itself.
 */
@Audited
@Singleton
public class OrderTools {

    private static final String ORDER_SERVICE = "The order service";
    private static final String AUTH_SERVICE = "The authentication service";

    private final OrderClient orders;
    private final ProductClient products;
    private final AuthClient auth;

    @Inject
    public OrderTools(@RestClient OrderClient orders, @RestClient ProductClient products, @RestClient AuthClient auth) {
        this.orders = orders;
        this.products = products;
        this.auth = auth;
    }

    @Tool(
            name = "create_order",
            description = "Places an order for the person the assistant is acting for. Their name and email come from "
                    + "their profile and the names and prices of the products from the catalog, none of them from the "
                    + "caller. The shipping address is one of their saved addresses (addressId, or the default one "
                    + "when omitted) or a one-off shippingAddress. "
                    + "The order starts PENDING and is confirmed or cancelled once payment and stock are settled. "
                    + "While it waits for payment, get_order returns payment: for a Pix the code to copy and the QR code, "
                    + "for a card the link of the page where the customer enters the card. "
                    + "Pass the same idempotencyKey when retrying so the order is not created twice",
            annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, openWorldHint = false))
    OrderView createOrder(
            @ToolArg(description = "The products to buy, each with a productId and a quantity of at least 1")
                    List<OrderLine> items,
            @ToolArg(description = "Id of a saved address, as returned by list_my_addresses", required = false)
                    Long addressId,
            @ToolArg(description = "A one-off address to ship to, instead of a saved one", required = false)
                    AddressView shippingAddress,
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
        if (addressId != null && shippingAddress != null) {
            throw new ToolCallException("Give either addressId or shippingAddress, not both");
        }
        List<OrderItemBody> lines = items.stream().map(this::toOrderItem).toList();
        ProfileView customer = DownstreamErrors.call(AUTH_SERVICE, auth::profile);
        AddressView destination = shippingAddress != null ? shippingAddress : savedAddress(addressId);
        CreateOrderBody order = new CreateOrderBody(
                customer.fullName(),
                customer.email(),
                lines,
                new MoneyView(shippingCost == null ? BigDecimal.ZERO : shippingCost, "BRL"),
                destination,
                null,
                paymentMethod);
        return DownstreamErrors.call(ORDER_SERVICE, () -> orders.create(order, idempotencyKey));
    }

    @Tool(
            name = "list_my_orders",
            description = "Lists the orders the person the assistant is acting for placed, newest first, "
                    + "page by page and without their items. Use get_order for the items and the payment",
            annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    List<OrderView> listMyOrders(
            @ToolArg(description = "Zero-based page number", required = false, defaultValue = "0") int page,
            @ToolArg(description = "Page size, from 1 to 100", required = false, defaultValue = "20") int size) {
        Paging.check(page, size);
        return DownstreamErrors.call(ORDER_SERVICE, () -> orders.findMine(page, size));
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

    private AddressView savedAddress(Long addressId) {
        List<SavedAddressView> saved = DownstreamErrors.call(AUTH_SERVICE, auth::addresses);
        if (addressId != null) {
            return saved.stream()
                    .filter(address -> addressId.equals(address.id()))
                    .findFirst()
                    .orElseThrow(() -> new ToolCallException("Address " + addressId + " was not found"))
                    .toAddress();
        }
        return saved.stream()
                .filter(SavedAddressView::isDefault)
                .findFirst()
                .or(() -> saved.size() == 1 ? Optional.of(saved.get(0)) : Optional.empty())
                .orElseThrow(
                        () -> new ToolCallException(
                                "There is no default saved address; pass addressId from list_my_addresses or a shippingAddress"))
                .toAddress();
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
