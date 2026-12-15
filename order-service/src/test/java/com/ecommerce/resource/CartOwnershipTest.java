package com.ecommerce.resource;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.ecommerce.dto.AddCartItemRequest;
import com.ecommerce.dto.CreateCartRequest;
import com.ecommerce.entity.Cart;
import com.ecommerce.service.CartService;
import com.ecommerce.valueobject.Money;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.http.TestHTTPEndpoint;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

@QuarkusTest
@TestHTTPEndpoint(CartResource.class)
class CartOwnershipTest {

    private static final AddCartItemRequest ITEM =
            new AddCartItemRequest("prod-1", "Gaming Chair", 1, new Money(new BigDecimal("100.00"), "BRL"));

    @Inject
    CartService cartService;

    private Long cartOf(String owner) {
        return cartService
                .createCart(new CreateCartRequest("jane@example.com"), owner)
                .id();
    }

    private String statusOf(Long id) {
        return QuarkusTransaction.requiringNew()
                .call(() -> Cart.<Cart>findById(id).status.name());
    }

    @Test
    @TestSecurity(user = "alice", roles = "CUSTOMER")
    void ownCart_canBeReadAndChanged() {
        Long id = cartOf("alice");

        given().when().get("/{id}", id).then().statusCode(200);
        given().contentType(ContentType.JSON)
                .body(ITEM)
                .when()
                .post("/{id}/items", id)
                .then()
                .statusCode(200);
    }

    @Test
    @TestSecurity(user = "bob", roles = "CUSTOMER")
    void anotherCustomersCart_isReportedAsNotFoundForEveryOperation() {
        Long id = cartOf("alice");

        given().when().get("/{id}", id).then().statusCode(404);
        given().contentType(ContentType.JSON)
                .body(ITEM)
                .when()
                .post("/{id}/items", id)
                .then()
                .statusCode(404);
        given().when().patch("/{id}/abandon", id).then().statusCode(404);

        assertEquals("ACTIVE", statusOf(id));
    }

    @Test
    @TestSecurity(user = "admin1", roles = "ADMIN")
    void admin_seesAnyCart() {
        Long id = cartOf("alice");

        given().when().get("/{id}", id).then().statusCode(200);
    }
}
