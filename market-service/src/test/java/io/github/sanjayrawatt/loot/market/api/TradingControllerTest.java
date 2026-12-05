package io.github.sanjayrawatt.loot.market.api;

import io.github.sanjayrawatt.loot.market.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "market.deadline-scan-interval=1h")
@AutoConfigureMockMvc
class TradingControllerTest {

    @Autowired
    private MockMvcTester mvc;

    private String listingBody(String itemId, long price) {
        return """
                {"sellerId":"alice","itemId":"%s","price":%d}
                """.formatted(itemId, price);
    }

    @Test
    void listingIsCreatedThenReplayed() {
        String key = UUID.randomUUID().toString();
        String body = listingBody(UUID.randomUUID().toString(), 400);

        assertThat(mvc.post().uri("/listings").header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body))
                .hasStatus(HttpStatus.CREATED)
                .bodyJson().extractingPath("$.status").isEqualTo("PENDING_ESCROW");
        assertThat(mvc.post().uri("/listings").header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body))
                .hasStatusOk()
                .hasHeader("Idempotent-Replayed", "true");
    }

    @Test
    void sameKeyDifferentBodyIs422() {
        String key = UUID.randomUUID().toString();
        String item = UUID.randomUUID().toString();
        mvc.post().uri("/listings").header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(listingBody(item, 400)).exchange();

        assertThat(mvc.post().uri("/listings").header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(listingBody(item, 401)))
                .hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
    }

    @Test
    void invalidRequestsAre400() {
        assertThat(mvc.post().uri("/listings").contentType(MediaType.APPLICATION_JSON)
                .content(listingBody(UUID.randomUUID().toString(), 400)))
                .hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(mvc.post().uri("/buy-orders").header("Idempotency-Key", "k")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"buyerId":"bob","itemType":"x","maxPrice":0}
                        """))
                .hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void unknownIdsAre404AndBookIsEmptyForNewType() {
        assertThat(mvc.get().uri("/listings/{id}", UUID.randomUUID())).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(mvc.delete().uri("/buy-orders/{id}", UUID.randomUUID())).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(mvc.get().uri("/market/nothing-here/book"))
                .hasStatusOk()
                .bodyJson().extractingPath("$.asks").asArray().isEmpty();
    }
}
