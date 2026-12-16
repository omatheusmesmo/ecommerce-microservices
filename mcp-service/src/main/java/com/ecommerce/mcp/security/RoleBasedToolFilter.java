package com.ecommerce.mcp.security;

import io.quarkiverse.mcp.server.FilterContext;
import io.quarkiverse.mcp.server.ToolFilter;
import io.quarkiverse.mcp.server.ToolManager.ToolInfo;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.Map;
import java.util.Set;

/**
 * Shows each caller only the tools their roles can use, and refuses a call to any other tool as if
 * it did not exist. This is the single place that maps tools to roles. It spares the assistant from
 * offering actions that are bound to fail: the downstream services still check the forwarded token,
 * so they remain the authority on what a role may do.
 *
 * <p>A tool missing from the map is hidden from everybody, and so is every tool when the identity
 * cannot be read, because the extension ignores a filter that throws and would then show them all.
 */
@ApplicationScoped
public class RoleBasedToolFilter implements ToolFilter {

    private static final String CUSTOMER = "CUSTOMER";
    private static final String SELLER = "SELLER";
    private static final String ADMIN = "ADMIN";

    private static final Set<String> EVERY_ROLE = Set.of(CUSTOMER, SELLER, ADMIN);
    private static final Set<String> BUYERS = Set.of(CUSTOMER, ADMIN);
    private static final Set<String> CATALOG_MANAGERS = Set.of(SELLER, ADMIN);
    private static final Set<String> ADMINISTRATORS = Set.of(ADMIN);

    private static final Map<String, Set<String>> ROLES_BY_TOOL = Map.ofEntries(
            Map.entry("list_products", EVERY_ROLE),
            Map.entry("list_products_by_category", EVERY_ROLE),
            Map.entry("get_product", EVERY_ROLE),
            Map.entry("list_categories", EVERY_ROLE),
            Map.entry("get_my_profile", EVERY_ROLE),
            Map.entry("list_my_addresses", EVERY_ROLE),
            Map.entry("create_order", BUYERS),
            Map.entry("list_my_orders", BUYERS),
            Map.entry("get_order", BUYERS),
            Map.entry("cancel_order", BUYERS),
            Map.entry("create_product", CATALOG_MANAGERS),
            Map.entry("list_orders", ADMINISTRATORS),
            Map.entry("update_order_status", ADMINISTRATORS));

    private final SecurityIdentity identity;

    @Inject
    public RoleBasedToolFilter(SecurityIdentity identity) {
        this.identity = identity;
    }

    @Override
    public boolean test(ToolInfo tool, FilterContext context) {
        try {
            Set<String> allowed = ROLES_BY_TOOL.getOrDefault(tool.name(), Set.of());
            return identity.getRoles().stream().anyMatch(allowed::contains);
        } catch (RuntimeException e) {
            return false;
        }
    }
}
