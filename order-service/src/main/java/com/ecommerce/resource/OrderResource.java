package com.ecommerce.resource;

import com.ecommerce.dto.CreateOrderRequest;
import com.ecommerce.dto.OrderResponse;
import com.ecommerce.dto.UpdateOrderStatusRequest;
import com.ecommerce.entity.OrderStatus;
import com.ecommerce.security.Caller;
import com.ecommerce.service.OrderService;
import io.quarkus.security.Authenticated;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.List;
import org.jboss.logging.Logger;

@Path("/orders")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class OrderResource {

    private static final Logger LOG = Logger.getLogger(OrderResource.class);

    @Inject
    OrderService orderService;

    @Inject
    SecurityIdentity identity;

    @POST
    @RolesAllowed({"CUSTOMER", "ADMIN"})
    public Response createOrder(
            @Valid CreateOrderRequest request, @HeaderParam("Idempotency-Key") String idempotencyKey) {
        LOG.infof("POST /orders - Creating order for: %s", request.customerName());

        OrderResponse response = orderService.createOrder(
                request, idempotencyKey, Caller.from(identity).subject());

        return Response.status(Response.Status.CREATED).entity(response).build();
    }

    @GET
    @RolesAllowed("ADMIN")
    public List<OrderResponse> findAll(
            @QueryParam("page") @DefaultValue("0") @Min(0) int page,
            @QueryParam("size") @DefaultValue("20") @Min(1) @Max(100) int size) {
        LOG.info("GET /orders - Listing orders");
        return orderService.findAll(page, size);
    }

    @GET
    @Path("/mine")
    @RolesAllowed({"CUSTOMER", "ADMIN"})
    public List<OrderResponse> findMine(
            @QueryParam("page") @DefaultValue("0") @Min(0) int page,
            @QueryParam("size") @DefaultValue("20") @Min(1) @Max(100) int size) {
        LOG.infof("GET /orders/mine - page %d, size %d", page, size);
        return orderService.findByOwner(Caller.from(identity).subject(), page, size);
    }

    @GET
    @Path("/{id}")
    @Authenticated
    public OrderResponse findById(@PathParam("id") Long id) {
        LOG.infof("GET /orders/%d", id);
        return orderService.findById(id, Caller.from(identity));
    }

    @GET
    @Path("/status/{status}")
    @RolesAllowed("ADMIN")
    public List<OrderResponse> findByStatus(
            @PathParam("status") OrderStatus status,
            @QueryParam("page") @DefaultValue("0") @Min(0) int page,
            @QueryParam("size") @DefaultValue("20") @Min(1) @Max(100) int size) {
        LOG.infof("GET /orders/status/%s", status);
        return orderService.findByStatus(status, page, size);
    }

    @GET
    @Path("/customer/{email}")
    @RolesAllowed("ADMIN")
    public List<OrderResponse> findByCustomerEmail(
            @PathParam("email") String email,
            @QueryParam("page") @DefaultValue("0") @Min(0) int page,
            @QueryParam("size") @DefaultValue("20") @Min(1) @Max(100) int size) {
        LOG.infof("GET /orders/customer/%s", email);
        return orderService.findByCustomerEmail(email, page, size);
    }

    @PUT
    @Path("/{id}/status")
    @RolesAllowed("ADMIN")
    public OrderResponse updateStatus(@PathParam("id") Long id, @Valid UpdateOrderStatusRequest request) {
        LOG.infof("PUT /orders/%d/status - New status:  %s", id, request.status());
        return orderService.updateStatus(id, request.status());
    }

    @PATCH
    @Path("/{id}/cancel")
    @RolesAllowed({"CUSTOMER", "ADMIN"})
    public OrderResponse cancelOrder(@PathParam("id") Long id) {
        LOG.infof("PATCH /orders/%d/cancel - Cancelling order", id);

        orderService.cancelOrder(id, Caller.from(identity));

        return orderService.findById(id);
    }
}
