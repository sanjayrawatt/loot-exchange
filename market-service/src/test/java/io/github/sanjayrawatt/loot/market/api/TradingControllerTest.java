package io.github.sanjayrawatt.loot.market.api;

import io.github.sanjayrawatt.loot.market.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "market.deadline-scan-interval=1h")
@AutoConfigureMockMvc
class TradingControllerTest {

    @Autowired
    private MockMvcTester mvc;

    private static RequestPostProcessor as(String playerId) {
        return jwt().jwt(j -> j.subject(playerId));
    }

    private String listingBody(String itemId, long price) {
        return """
                {"itemId":"%s","price":%d}
                """.formatted(itemId, price);
    }

    private String placeListing(String seller) throws Exception {
        String body = mvc.post().uri("/listings").with(as(seller)).header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(listingBody(UUID.randomUUID().toString(), 400))
                .exchange().getResponse().getContentAsString();
        return body.replaceAll(".*\"listingId\":\"([^\"]+)\".*", "$1");
    }

    @Test
    void listingIsCreatedThenReplayed() {
        String key = UUID.randomUUID().toString();
        String body = listingBody(UUID.randomUUID().toString(), 400);

        assertThat(mvc.post().uri("/listings").with(as("alice")).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body))
                .hasStatus(HttpStatus.CREATED)
                .bodyJson().extractingPath("$.status").isEqualTo("PENDING_ESCROW");
        assertThat(mvc.post().uri("/listings").with(as("alice")).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body))
                .hasStatusOk()
                .hasHeader("Idempotent-Replayed", "true");
    }

    @Test
    void sameKeyDifferentBodyIs422() {
        String key = UUID.randomUUID().toString();
        String item = UUID.randomUUID().toString();
        mvc.post().uri("/listings").with(as("alice")).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(listingBody(item, 400)).exchange();

        assertThat(mvc.post().uri("/listings").with(as("alice")).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(listingBody(item, 401)))
                .hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
    }

    @Test
    void invalidRequestsAre400() {
        assertThat(mvc.post().uri("/listings").with(as("alice")).contentType(MediaType.APPLICATION_JSON)
                .content(listingBody(UUID.randomUUID().toString(), 400)))
                .hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(mvc.post().uri("/buy-orders").with(as("bob")).header("Idempotency-Key", "k")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"itemType":"x","maxPrice":0}
                        """))
                .hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void unknownIdsAre404AndBookIsEmptyForNewType() {
        assertThat(mvc.get().uri("/listings/{id}", UUID.randomUUID()).with(as("alice"))).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(mvc.delete().uri("/buy-orders/{id}", UUID.randomUUID()).with(as("alice")))
                .hasStatus(HttpStatus.NOT_FOUND);
        assertThat(mvc.get().uri("/market/nothing-here/book"))
                .hasStatusOk()
                .bodyJson().extractingPath("$.asks").asArray().isEmpty();
    }

    @Test
    void sellerComesFromTheTokenNotTheBody() {
        assertThat(mvc.post().uri("/listings").with(as("alice")).header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"sellerId":"mallory","itemId":"%s","price":400}
                        """.formatted(UUID.randomUUID())))
                .hasStatus(HttpStatus.CREATED)
                .bodyJson().extractingPath("$.sellerId").isEqualTo("alice");
    }

    @Test
    void writesNeedATokenButMarketDataIsPublic() {
        assertThat(mvc.post().uri("/listings").header("Idempotency-Key", "k").contentType(MediaType.APPLICATION_JSON)
                .content(listingBody(UUID.randomUUID().toString(), 400)))
                .hasStatus(HttpStatus.UNAUTHORIZED)
                .headers().containsHeader("WWW-Authenticate");
        assertThat(mvc.get().uri("/listings/{id}", UUID.randomUUID())).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.get().uri("/market/public-type/book")).hasStatusOk();
        assertThat(mvc.get().uri("/trades")).hasStatusOk();
    }

    @Test
    void onlyTheSellerCanCancelAListing() throws Exception {
        String listingId = placeListing("alice");

        assertThat(mvc.delete().uri("/listings/{id}", listingId).with(as("mallory"))).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.get().uri("/listings/{id}", listingId).with(as("alice")))
                .bodyJson().extractingPath("$.status").isEqualTo("PENDING_ESCROW");
    }

    @Test
    void myListingsShowOnlyMine() throws Exception {
        String seller = "seller-" + UUID.randomUUID().toString().substring(0, 8);
        String listingId = placeListing(seller);

        assertThat(mvc.get().uri("/me/listings").with(as(seller)))
                .hasStatusOk().bodyJson().extractingPath("$[*].listingId").asArray().containsExactly(listingId);
        assertThat(mvc.get().uri("/me/listings").with(as("someone-else")))
                .hasStatusOk().bodyJson().extractingPath("$[*].listingId").asArray().doesNotContain(listingId);
        assertThat(mvc.get().uri("/me/buy-orders").with(as(seller)))
                .hasStatusOk().bodyJson().extractingPath("$").asArray().isEmpty();
    }

    @Test
    void offersAreVisibleOnlyToTheTwoPlayersAndOnlyTheRecipientAccepts() throws Exception {
        String body = mvc.post().uri("/offers").with(as("rahul")).header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"proposerId":"priya","recipientId":"priya","proposerItems":["%s"],"proposerCoins":0,
                         "recipientItems":[],"recipientCoins":10}
                        """.formatted(UUID.randomUUID()))
                .exchange().getResponse().getContentAsString();
        assertThat(body).contains("\"proposerId\":\"rahul\"");
        String offerId = body.replaceAll(".*\"offerId\":\"([^\"]+)\".*", "$1");

        assertThat(mvc.get().uri("/offers/{id}", offerId).with(as("mallory"))).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.get().uri("/offers/{id}", offerId).with(as("priya"))).hasStatusOk();
        assertThat(mvc.post().uri("/offers/{id}/accept", offerId).with(as("rahul"))).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.post().uri("/offers/{id}/cancel", offerId).with(as("priya"))).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.get().uri("/me/offers").with(as("priya")))
                .hasStatusOk().bodyJson().extractingPath("$[0].offerId").isEqualTo(offerId);
    }
}
