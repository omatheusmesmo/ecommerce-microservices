package com.ecommerce.mcp.tool;

import com.ecommerce.mcp.client.ProductClient;
import com.ecommerce.mcp.dto.CreateProductBody;
import com.ecommerce.mcp.dto.MoneyView;
import com.ecommerce.mcp.dto.ProductView;
import com.ecommerce.mcp.dto.StockLocationView;
import com.ecommerce.mcp.security.Audited;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.math.BigDecimal;
import java.util.List;
import org.eclipse.microprofile.rest.client.inject.RestClient;

/**
 * MCP tools for the people who run the catalog. A product has no owner, so any seller or
 * administrator can create one; the product-service decides on the forwarded token.
 */
@Audited
@Singleton
public class CatalogManagementTools {

    private static final String PRODUCT_SERVICE = "The product service";
    private static final String DEFAULT_LOCATION = "DEFAULT";

    private final ProductClient products;

    @Inject
    public CatalogManagementTools(@RestClient ProductClient products) {
        this.products = products;
    }

    @Tool(
            name = "create_product",
            description = "Creates a product in the catalog, with its stock at the default location. Use "
                    + "list_categories to find the categoryId",
            annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, openWorldHint = false))
    ProductView createProduct(
            @ToolArg(description = "The product name, from 2 to 100 characters") String name,
            @ToolArg(description = "A description of up to 500 characters", required = false) String description,
            @ToolArg(description = "The price, greater than zero") BigDecimal price,
            @ToolArg(description = "The currency of the price", required = false, defaultValue = "BRL") String currency,
            @ToolArg(description = "How many units are in stock, zero or more") int stock,
            @ToolArg(description = "The id of the category of the product") String categoryId) {
        if (name == null || name.isBlank()) {
            throw new ToolCallException("A product needs a name");
        }
        if (price == null || price.signum() <= 0) {
            throw new ToolCallException("The price must be greater than zero");
        }
        if (stock < 0) {
            throw new ToolCallException("The stock cannot be negative");
        }
        if (categoryId == null || categoryId.isBlank()) {
            throw new ToolCallException("A product needs a categoryId");
        }
        CreateProductBody product = new CreateProductBody(
                name.strip(),
                description,
                new MoneyView(price, currency == null || currency.isBlank() ? "BRL" : currency),
                List.of(new StockLocationView(DEFAULT_LOCATION, stock, 0)),
                categoryId.strip());
        return DownstreamErrors.call(PRODUCT_SERVICE, () -> products.create(product));
    }
}
