package com.ecommerce.mcp.tool;

import com.ecommerce.mcp.client.AuthClient;
import com.ecommerce.mcp.dto.ProfileView;
import com.ecommerce.mcp.dto.SavedAddressView;
import com.ecommerce.mcp.security.Audited;
import io.quarkiverse.mcp.server.Tool;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import org.eclipse.microprofile.rest.client.inject.RestClient;

/**
 * MCP tools that tell who the caller is and where they can receive an order. They read the data of
 * the owner of the token, so there is no way to ask for another person's profile.
 */
@Audited
@Singleton
public class AccountTools {

    private static final String AUTH_SERVICE = "The authentication service";

    private final AuthClient auth;

    @Inject
    public AccountTools(@RestClient AuthClient auth) {
        this.auth = auth;
    }

    @Tool(
            name = "get_my_profile",
            description = "Returns the name, the email and the role of the person the assistant is acting for",
            annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    ProfileView getMyProfile() {
        return DownstreamErrors.call(AUTH_SERVICE, auth::profile);
    }

    @Tool(
            name = "list_my_addresses",
            description = "Lists the shipping addresses the customer saved, with the id to pass to create_order "
                    + "as addressId and which one is the default",
            annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    List<SavedAddressView> listMyAddresses() {
        return DownstreamErrors.call(AUTH_SERVICE, auth::addresses);
    }
}
