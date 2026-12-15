package com.ecommerce.mcp.tool;

import io.quarkiverse.mcp.server.ToolCallException;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.WebApplicationException;
import java.util.function.Supplier;

/**
 * Turns the failures of a downstream call into a tool error result the assistant can read and act
 * on, instead of a protocol error.
 */
final class DownstreamErrors {

    private DownstreamErrors() {}

    static <T> T call(String subject, Supplier<T> downstreamCall) {
        try {
            return downstreamCall.get();
        } catch (WebApplicationException e) {
            throw new ToolCallException(describe(subject, e.getResponse().getStatus()), e);
        } catch (ProcessingException e) {
            throw new ToolCallException(subject + " is unavailable right now, try again shortly", e);
        }
    }

    private static String describe(String subject, int status) {
        return switch (status) {
            case 400 -> subject + " rejected the request as invalid";
            case 401 -> "The caller is not authenticated for " + subject;
            case 403 -> "The caller is not allowed to do this on " + subject;
            case 404 -> subject + " was not found";
            case 409 -> subject + " is in a state that does not allow this";
            default -> subject + " failed with HTTP " + status;
        };
    }
}
