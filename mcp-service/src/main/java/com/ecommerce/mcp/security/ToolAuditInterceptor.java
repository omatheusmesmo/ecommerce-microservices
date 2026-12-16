package com.ecommerce.mcp.security;

import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InvocationContext;
import java.util.TreeSet;
import org.jboss.logging.Logger;

/**
 * Writes one line per tool call to the {@code mcp.audit} logger: who called which tool, with what
 * outcome and how long it took. The arguments and the results are never logged, because they carry
 * emails, addresses and the payment link, which holds a payment token.
 */
@Audited
@Interceptor
@Priority(Interceptor.Priority.APPLICATION)
public class ToolAuditInterceptor {

    static final String LOGGER_NAME = "mcp.audit";

    private static final Logger AUDIT = Logger.getLogger(LOGGER_NAME);

    private final SecurityIdentity identity;

    @Inject
    public ToolAuditInterceptor(SecurityIdentity identity) {
        this.identity = identity;
    }

    @AroundInvoke
    Object audit(InvocationContext context) throws Exception {
        long startedAt = System.nanoTime();
        String outcome = "ok";
        try {
            return context.proceed();
        } catch (ToolCallException e) {
            outcome = "refused";
            throw e;
        } catch (Exception e) {
            outcome = "failed";
            throw e;
        } finally {
            long millis = (System.nanoTime() - startedAt) / 1_000_000;
            AUDIT.infof(
                    "tool=%s subject=%s roles=%s outcome=%s durationMs=%d",
                    toolName(context), subject(), roles(), outcome, millis);
        }
    }

    private static String toolName(InvocationContext context) {
        Tool tool = context.getMethod().getAnnotation(Tool.class);
        return tool == null || tool.name().equals(Tool.ELEMENT_NAME)
                ? context.getMethod().getName()
                : tool.name();
    }

    private String subject() {
        try {
            return identity.getPrincipal().getName();
        } catch (RuntimeException e) {
            return "unknown";
        }
    }

    private String roles() {
        try {
            return new TreeSet<>(identity.getRoles()).toString();
        } catch (RuntimeException e) {
            return "[]";
        }
    }
}
