# MCP Service

Quarkus microservice that exposes the platform to AI assistants over the [Model Context Protocol](https://modelcontextprotocol.io). It has no database and no events of its own: every tool calls the product-service or the order-service on behalf of the caller.

## What it provides

| Tool | What it does | Downstream |
| :--- | :--- | :--- |
| `list_products` | Lists the active products, page by page | product-service |
| `list_products_by_category` | Lists the products of one category | product-service |
| `get_product` | Returns one product with its price and stock | product-service |
| `list_categories` | Lists the top-level categories | product-service |
| `create_order` | Places an order, reading names and prices from the catalog | product-service, order-service |
| `get_order` | Returns an order with its status | order-service |
| `cancel_order` | Cancels an order that has not shipped | order-service |

The prices of an order are read from the catalog and never taken from the caller. `create_order` accepts an optional `idempotencyKey`, which makes a retry safe. A downstream failure comes back as a tool error that the assistant can read (for example `The order was not found`), not as a protocol error.

## Protocol

The streamable HTTP transport is served at `/mcp`, with `quarkus-mcp-server-http` 3.0.0.Beta1. It speaks the `2026-07-28` stateless protocol version and the stateful ones up to `2025-11-25`. The extension is a beta because it is the first release built on Quarkus 4.

## Security

`/mcp` requires a JWT issued by the authentication-service. The token is forwarded as is to the downstream service, so the roles of the caller are enforced there: a `CUSTOMER` can place and cancel orders, only an `ADMIN` can list them all.

## Running

```bash
./mvnw quarkus:dev
```

In dev the service listens on `8086`; in compose it is published on `8086`. Point an MCP client at `http://localhost:8086/mcp` and send `Authorization: Bearer <token>`.

## Configuration

| Variable | Purpose |
| :--- | :--- |
| `PRODUCT_SERVICE_URL` | Base URL of the product-service |
| `ORDER_SERVICE_URL` | Base URL of the order-service |
| `JWT_PUBLIC_KEY_LOCATION` | Public key that verifies the tokens, as in the other services |

## Tests

```bash
./mvnw test
```

The tests start the service with the real MCP test client and stub both downstream services, so they check what actually reaches them: the forwarded token, the idempotency key and the body of the order.
