# MCP Service

Quarkus microservice that exposes the platform to AI assistants over the [Model Context Protocol](https://modelcontextprotocol.io). It has no database and no events of its own: every tool calls the product-service, the order-service or the authentication-service on behalf of the caller.

## What it provides

Each caller sees only the tools of their role. `tools/list` hides the others and a call by name is refused as an unknown tool. The map from tool to roles lives in `RoleBasedToolFilter`.

| Tool | What it does | Roles | Downstream |
| :--- | :--- | :--- | :--- |
| `list_products` | Lists the active products, page by page | all | product-service |
| `list_products_by_category` | Lists the products of one category | all | product-service |
| `get_product` | Returns one product with its price and stock | all | product-service |
| `list_categories` | Lists the top-level categories | all | product-service |
| `get_my_profile` | Returns the name, email and role of the caller | all | authentication-service |
| `list_my_addresses` | Lists the saved shipping addresses, with the default one | all | authentication-service |
| `create_order` | Places an order for the caller, reading names and prices from the catalog | `CUSTOMER`, `ADMIN` | product, order, authentication |
| `list_my_orders` | Lists the orders of the caller, newest first | `CUSTOMER`, `ADMIN` | order-service |
| `get_order` | Returns an order of the caller with its status | `CUSTOMER`, `ADMIN` | order-service |
| `cancel_order` | Cancels an order of the caller that has not shipped | `CUSTOMER`, `ADMIN` | order-service |
| `create_product` | Adds a product with its stock at the default location | `SELLER`, `ADMIN` | product-service |
| `list_orders` | Lists the orders of every customer, by status or by customer email | `ADMIN` | order-service |
| `update_order_status` | Moves an order along its lifecycle, for example to `SHIPPED` | `ADMIN` | order-service |

The caller is always the owner of the token. `create_order` takes the customer name and email from the profile, never from the assistant, and ships to a saved address (`addressId`, or the default one) or to a one-off `shippingAddress`. The prices of an order are read from the catalog and never taken from the caller. `create_order` accepts an optional `idempotencyKey`, which makes a retry safe.

`page` and `size` are checked before any call: the page starts at 0 and the size goes from 1 to 100. A downstream failure comes back as a tool error that the assistant can read (for example `The order was not found`), not as a protocol error.

Products have no owner, so any seller can create a product; there is no tool to change or delete one yet.

## Protocol

The streamable HTTP transport is served at `/mcp`, with `quarkus-mcp-server-http` 3.0.0.Beta1. It speaks the `2026-07-28` stateless protocol version and the stateful ones up to `2025-11-25`. The extension is a beta because it is the first release built on Quarkus 4.

## Security

`/mcp` requires a JWT issued by the authentication-service. The token is forwarded as is to the downstream service, so the downstream services have the last word on what a role may do. Hiding a tool from a role only spares the assistant from offering actions that are bound to fail.

## Audit

Every tool call writes one line to the `mcp.audit` logger with the subject of the token, its roles, the tool, the outcome (`ok`, `refused` for a tool error, `failed`) and the duration. The arguments and the results are never logged: they carry emails and addresses, and the payment link of an order holds a payment token. For the same reason do not turn on the traffic logging of the MCP extension.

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
| `AUTH_SERVICE_URL` | Base URL of the authentication-service |
| `JWT_PUBLIC_KEY_LOCATION` | Public key that verifies the tokens, as in the other services |

## Tests

```bash
./mvnw test
```

The tests start the service with the real MCP test client and stub the three downstream services, so they check what actually reaches them: the forwarded token, the idempotency key, the body of the order and the tool list of each role.
