package com.ecommerce.mcp.security;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.ContextNotActiveException;
import jakarta.inject.Inject;
import jakarta.ws.rs.client.ClientRequestContext;
import jakarta.ws.rs.client.ClientRequestFilter;
import jakarta.ws.rs.core.HttpHeaders;
import org.eclipse.microprofile.jwt.JsonWebToken;

/**
 * Forwards the JWT of the caller to the downstream service, so the downstream roles keep deciding
 * what the caller may do. The MCP endpoint is not a JAX-RS request, which rules out header
 * propagation by configuration; the token is read from the active request instead.
 */
@ApplicationScoped
public class BearerTokenForwardingFilter implements ClientRequestFilter {

    private final JsonWebToken jwt;

    @Inject
    public BearerTokenForwardingFilter(JsonWebToken jwt) {
        this.jwt = jwt;
    }

    @Override
    public void filter(ClientRequestContext requestContext) {
        String rawToken = rawTokenOfCaller();
        if (rawToken != null) {
            requestContext.getHeaders().putSingle(HttpHeaders.AUTHORIZATION, "Bearer " + rawToken);
        }
    }

    private String rawTokenOfCaller() {
        try {
            return jwt.getRawToken();
        } catch (ContextNotActiveException e) {
            return null;
        }
    }
}
