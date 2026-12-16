package com.ecommerce.mcp.client;

import com.ecommerce.mcp.dto.CreateOrderBody;
import com.ecommerce.mcp.dto.OrderView;
import com.ecommerce.mcp.dto.UpdateStatusBody;
import com.ecommerce.mcp.security.BearerTokenForwardingFilter;
import jakarta.ws.rs.Consumes;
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
import java.util.List;
import org.eclipse.microprofile.rest.client.annotation.RegisterProvider;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

@Path("/orders")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@RegisterRestClient(configKey = "order-service")
@RegisterProvider(BearerTokenForwardingFilter.class)
public interface OrderClient {

    @POST
    OrderView create(CreateOrderBody order, @HeaderParam("Idempotency-Key") String idempotencyKey);

    @GET
    @Path("/mine")
    List<OrderView> findMine(@QueryParam("page") int page, @QueryParam("size") int size);

    @GET
    List<OrderView> findAll(@QueryParam("page") int page, @QueryParam("size") int size);

    @GET
    @Path("/status/{status}")
    List<OrderView> findByStatus(
            @PathParam("status") String status, @QueryParam("page") int page, @QueryParam("size") int size);

    @GET
    @Path("/customer/{email}")
    List<OrderView> findByCustomer(
            @PathParam("email") String email, @QueryParam("page") int page, @QueryParam("size") int size);

    @PUT
    @Path("/{id}/status")
    OrderView updateStatus(@PathParam("id") Long id, UpdateStatusBody body);

    @GET
    @Path("/{id}")
    OrderView findById(@PathParam("id") Long id);

    @PATCH
    @Path("/{id}/cancel")
    OrderView cancel(@PathParam("id") Long id);
}
