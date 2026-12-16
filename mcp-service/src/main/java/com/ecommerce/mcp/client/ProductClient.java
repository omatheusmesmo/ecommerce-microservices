package com.ecommerce.mcp.client;

import com.ecommerce.mcp.dto.CategoryView;
import com.ecommerce.mcp.dto.CreateProductBody;
import com.ecommerce.mcp.dto.ProductView;
import com.ecommerce.mcp.security.BearerTokenForwardingFilter;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import java.util.List;
import org.eclipse.microprofile.rest.client.annotation.RegisterProvider;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

@Path("/")
@Produces(MediaType.APPLICATION_JSON)
@RegisterRestClient(configKey = "product-service")
@RegisterProvider(BearerTokenForwardingFilter.class)
public interface ProductClient {

    @GET
    @Path("/products/active")
    List<ProductView> findActiveProducts(@QueryParam("page") int page, @QueryParam("size") int size);

    @GET
    @Path("/products/category/{categoryId}")
    List<ProductView> findByCategory(
            @PathParam("categoryId") String categoryId, @QueryParam("page") int page, @QueryParam("size") int size);

    @GET
    @Path("/products/{id}")
    ProductView findById(@PathParam("id") String id);

    @POST
    @Path("/products")
    @Consumes(MediaType.APPLICATION_JSON)
    ProductView create(CreateProductBody product);

    @GET
    @Path("/categories")
    List<CategoryView> findRootCategories();
}
