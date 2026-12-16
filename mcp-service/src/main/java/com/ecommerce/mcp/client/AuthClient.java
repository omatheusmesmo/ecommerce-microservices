package com.ecommerce.mcp.client;

import com.ecommerce.mcp.dto.ProfileView;
import com.ecommerce.mcp.dto.SavedAddressView;
import com.ecommerce.mcp.security.BearerTokenForwardingFilter;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.util.List;
import org.eclipse.microprofile.rest.client.annotation.RegisterProvider;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

/**
 * The part of the authentication-service that tells who the caller is: the profile and the saved
 * addresses. Both answer for the owner of the forwarded token, so the assistant never has to be
 * told a name, an email or an address id that belongs to someone else.
 */
@Path("/users")
@Produces(MediaType.APPLICATION_JSON)
@RegisterRestClient(configKey = "auth-service")
@RegisterProvider(BearerTokenForwardingFilter.class)
public interface AuthClient {

    @GET
    @Path("/profile")
    ProfileView profile();

    @GET
    @Path("/me/addresses")
    List<SavedAddressView> addresses();
}
