# Event schemas

JSON Schemas (draft 2020-12) for the events the services publish on Kafka. They are the written contract between producers and consumers.

| Schema | Producer | Topic |
|---|---|---|
| `product-created` | product-service | `product-created` |
| `product-updated` | product-service | `product-updated` |
| `product-deleted` | product-service | `product-deleted` |
| `stock-changed` | product-service | `stock-changed` |
| `order-created` | order-service | `outbox.event.Order` (event type `OrderCreated`) |
| `order-status-changed` | order-service | `outbox.event.Order` (event type `OrderStatusChanged`) |
| `token-url` | authentication-service | `authentication-email` |
| `token-confirmation` | authentication-service | `authentication-email` |

The SAGA commands and replies (stock reservation, payment) and the payment events are not covered yet.

## Conventions

- One file per event, named `<event>.schema.json`, with `$id` `urn:ecommerce:event:<event>`.
- Every field the producer writes is `required`, and `additionalProperties` is `false`. A producer that adds, renames or retypes a field has to change the schema in the same pull request, which makes the change visible to the consumers' owners.
- Dates are `LocalDateTime` values serialized by Jackson as ISO-8601 strings without offset.
- Money is `{ "amount": number, "currency": "BRL" }`, repeated under `$defs` in each schema that uses it.
- Compatibility rule for changes: adding an optional field and widening an enum are compatible; removing or renaming a field and narrowing a type are not.

## How they are checked

Each producing service has an `EventSchemaTest` that builds real event objects, serializes them with Jackson and validates the JSON against the schema in this folder. The tests are plain JUnit tests, so they need no container and run with `mvn test -Dtest=EventSchemaTest` inside the service.

When you change an event record, update its schema and run that test.

## What comes next

These files are the base for the registry (Apicurio) and consumer contract (Pact) work: the registry will store them and the consumer contracts will check which fields each consumer reads.
