package io.github.sanjayrawatt.checkout.contracts;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class MessageJsonTest {

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void commandRoundTripsWithTypeField() {
        var cmd = new InventoryCommand.ReserveStock(UUID.randomUUID(), UUID.randomUUID(),
                List.of(new InventoryCommand.Line("p1", 2)));

        String text = json.writeValueAsString(cmd);
        InventoryCommand back = json.readValue(text, InventoryCommand.class);

        assertThat(text).contains("\"type\":\"ReserveStock\"");
        assertThat(back).isEqualTo(cmd);
    }

    @Test
    void replyDeserializesToRightSubtype() {
        var reply = new PaymentReply.PaymentDeclined(UUID.randomUUID(), UUID.randomUUID(), "insufficient funds");

        PaymentReply back = json.readValue(json.writeValueAsString(reply), PaymentReply.class);

        assertThat(back).isInstanceOf(PaymentReply.PaymentDeclined.class).isEqualTo(reply);
    }
}
