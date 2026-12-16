# Contracts

Consumer-driven contracts of the Kafka events, written with [Pact](https://docs.pact.io/) (`pact-jvm`, message pacts). They complete the JSON Schemas in `schemas/`: a schema says what a producer may publish, a pact says what a consumer actually reads.

There is no broker. The pact files are committed in `pacts/`, and both sides run in the normal build of their module.

| Pact | Consumer | Provider |
| :--- | :--- | :--- |
| `notification-service-product-service.json` | notification-service | product-service |
| `notification-service-order-service.json` | notification-service | order-service |
| `product-service-order-service.json` | product-service | order-service |
| `order-service-product-service.json` | order-service | product-service |
| `payment-service-order-service.json` | payment-service | order-service |
| `order-service-payment-service.json` | order-service | payment-service |
| `notification-service-authentication-service.json` | notification-service | authentication-service |

## How it works

- The consumer writes the contract. A test in the consumer module (for example `ProductEventsContractTest`) describes the event with type matchers, feeds the example to the real handler and writes the pact to `contracts/pacts`.
- The provider verifies it. A test in the provider module (`NotificationContractVerificationTest`) builds the events the service publishes, and Pact checks them against every pact addressed to it.

## Changing an event

1. Change the consumer test if the consumer needs the new shape, and run it: it writes the pact file.
2. Commit the pact file with the change.
3. The provider build fails until the events it publishes satisfy the pact.

The CI deletes the pacts a module writes as consumer, runs its tests and fails if `contracts/pacts` differs from what is committed, so a changed, renamed or removed interaction cannot be merged without its pact file.

Pact merges what a test writes into the file that already exists, by interaction description. Adding or changing an interaction is picked up, but renaming or removing one leaves the old interaction in the file, and the provider keeps verifying it. After a rename or a removal, delete the pact file and run all the consumer tests of the module, so the file is rebuilt from every class that writes to it. Running `-Dpact.writer.overwrite=true` on a single test class is not a substitute: it replaces the whole file with that class's interactions only.

## Pitfalls

- A pact file holds every interaction of a consumer and provider pair, so one verification class per pair must verify them all. A second class for the same pair fails with "cannot access a member ... with package access", because each one is handed interactions it does not implement.
- The verifier looks for the method of an interaction by its description among every class of the scanned package, so a description must be unique across all the pacts verified from that package. Two classes with the same description ("an order created event" for the notification-service and for the product-service) collide.
- A stale interaction in a pact file produces the same error as a collision. If a verification class runs more tests than it has methods, look for a leftover description in the pact file (see "Changing an event").
