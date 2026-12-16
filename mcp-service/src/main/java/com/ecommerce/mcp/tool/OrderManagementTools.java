package com.ecommerce.mcp.tool;

import com.ecommerce.mcp.client.OrderClient;
import com.ecommerce.mcp.dto.OrderView;
import com.ecommerce.mcp.dto.UpdateStatusBody;
import com.ecommerce.mcp.security.Audited;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Set;
import org.eclipse.microprofile.rest.client.inject.RestClient;

/**
 * MCP tools for the administrators who follow and move the orders of every customer. The
 * order-service decides on the forwarded token and validates the status transitions.
 */
@Audited
@Singleton
public class OrderManagementTools {

    private static final String ORDER_SERVICE = "The order service";
    private static final Set<String> STATUSES = Set.of("PENDING", "CONFIRMED", "SHIPPED", "DELIVERED", "CANCELLED");

    private final OrderClient orders;

    @Inject
    public OrderManagementTools(@RestClient OrderClient orders) {
        this.orders = orders;
    }

    @Tool(
            name = "list_orders",
            description = "Lists the orders of all customers, newest first, one page at a time. Filter by status "
                    + "or by the email of the customer, not both",
            annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    List<OrderView> listOrders(
            @ToolArg(
                            description = "Only orders in this status: PENDING, CONFIRMED, SHIPPED, DELIVERED or "
                                    + "CANCELLED",
                            required = false)
                    String status,
            @ToolArg(description = "Only the orders of the customer with this email", required = false)
                    String customerEmail,
            @ToolArg(description = "Zero-based page number", required = false, defaultValue = "0") int page,
            @ToolArg(description = "Page size, from 1 to 100", required = false, defaultValue = "20") int size) {
        Paging.check(page, size);
        boolean byStatus = status != null && !status.isBlank();
        boolean byCustomer = customerEmail != null && !customerEmail.isBlank();
        if (byStatus && byCustomer) {
            throw new ToolCallException("Filter by status or by customerEmail, not both");
        }
        if (byStatus) {
            String wanted = knownStatus(status);
            return DownstreamErrors.call(ORDER_SERVICE, () -> orders.findByStatus(wanted, page, size));
        }
        if (byCustomer) {
            return DownstreamErrors.call(ORDER_SERVICE, () -> orders.findByCustomer(customerEmail.strip(), page, size));
        }
        return DownstreamErrors.call(ORDER_SERVICE, () -> orders.findAll(page, size));
    }

    @Tool(
            name = "update_order_status",
            description = "Moves an order to another status, such as SHIPPED when it leaves the warehouse and "
                    + "DELIVERED when it arrives. The order service refuses a transition the order cannot make",
            annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, openWorldHint = false))
    OrderView updateOrderStatus(
            @ToolArg(description = "The order id") long orderId,
            @ToolArg(description = "The new status: PENDING, CONFIRMED, SHIPPED, DELIVERED or CANCELLED")
                    String status) {
        UpdateStatusBody body = new UpdateStatusBody(knownStatus(status));
        return DownstreamErrors.call("The order", () -> orders.updateStatus(orderId, body));
    }

    private static String knownStatus(String status) {
        String normalized = status == null ? "" : status.strip().toUpperCase(java.util.Locale.ROOT);
        if (!STATUSES.contains(normalized)) {
            throw new ToolCallException("The status must be one of PENDING, CONFIRMED, SHIPPED, DELIVERED, CANCELLED");
        }
        return normalized;
    }
}
