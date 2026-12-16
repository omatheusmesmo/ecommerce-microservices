package com.ecommerce.mcp.tool;

import io.quarkiverse.mcp.server.ToolCallException;

/**
 * Checks the page and the size an assistant asks for before they reach a downstream service.
 */
final class Paging {

    static final int MAX_SIZE = 100;

    private Paging() {}

    static void check(int page, int size) {
        if (page < 0) {
            throw new ToolCallException("The page must be 0 or greater");
        }
        if (size < 1 || size > MAX_SIZE) {
            throw new ToolCallException("The size must be from 1 to " + MAX_SIZE);
        }
    }
}
