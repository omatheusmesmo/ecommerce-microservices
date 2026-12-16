package com.ecommerce.mcp.tool;

import com.ecommerce.mcp.client.ProductClient;
import com.ecommerce.mcp.dto.CategoryView;
import com.ecommerce.mcp.dto.ProductView;
import com.ecommerce.mcp.security.Audited;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import org.eclipse.microprofile.rest.client.inject.RestClient;

/**
 * MCP tools that read the catalog. They answer "what can be ordered" before an order is placed.
 */
@Audited
@Singleton
public class ProductTools {

    private static final String PRODUCT_SERVICE = "The product service";

    private final ProductClient products;

    @Inject
    public ProductTools(@RestClient ProductClient products) {
        this.products = products;
    }

    @Tool(
            name = "list_products",
            description = "Lists the active products of the catalog, page by page",
            annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    List<ProductView> listProducts(
            @ToolArg(description = "Zero-based page number", required = false, defaultValue = "0") int page,
            @ToolArg(description = "Page size, from 1 to 100", required = false, defaultValue = "20") int size) {
        Paging.check(page, size);
        return DownstreamErrors.call(PRODUCT_SERVICE, () -> products.findActiveProducts(page, size));
    }

    @Tool(
            name = "list_products_by_category",
            description = "Lists the products of one category, page by page",
            annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    List<ProductView> listProductsByCategory(
            @ToolArg(description = "The category id, as returned by list_categories") String categoryId,
            @ToolArg(description = "Zero-based page number", required = false, defaultValue = "0") int page,
            @ToolArg(description = "Page size, from 1 to 100", required = false, defaultValue = "20") int size) {
        Paging.check(page, size);
        return DownstreamErrors.call(PRODUCT_SERVICE, () -> products.findByCategory(categoryId, page, size));
    }

    @Tool(
            name = "get_product",
            description = "Returns one product with its price and the stock it holds in each location",
            annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    ProductView getProduct(@ToolArg(description = "The product id") String productId) {
        return DownstreamErrors.call("The product", () -> products.findById(productId));
    }

    @Tool(
            name = "list_categories",
            description = "Lists the top-level categories of the catalog",
            annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    List<CategoryView> listCategories() {
        return DownstreamErrors.call(PRODUCT_SERVICE, products::findRootCategories);
    }
}
