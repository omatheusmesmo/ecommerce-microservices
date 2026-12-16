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

1. Change the consumer test if the consumer needs the new shape, and run it: it rewrites the pact file.
2. Commit the pact file with the change.
3. The provider build fails until the events it publishes satisfy the pact.

A pact file that is out of date with its consumer test shows up as a diff after running the consumer tests.

## Pitfalls

- A pact file holds every interaction of a consumer and provider pair, so one verification class per pair must verify them all. A second class for the same pair fails with "cannot access a member ... with package access", because each one is handed interactions it does not implement.
- The verifier finds the method of an interaction by its description inside the scanned package, and a description that starts with another interaction's description was handed to that interaction's method ("an order created event" and "an order created event for ..."). Keep descriptions of different pairs from starting alike.
