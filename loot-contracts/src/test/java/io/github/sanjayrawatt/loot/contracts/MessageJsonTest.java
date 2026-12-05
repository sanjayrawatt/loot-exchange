package io.github.sanjayrawatt.loot.contracts;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class MessageJsonTest {

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void commandRoundTripsWithTypeField() {
        var cmd = new ItemCommand.TransferItem(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), "alice", "bob");

        String text = json.writeValueAsString(cmd);
        ItemCommand back = json.readValue(text, ItemCommand.class);

        assertThat(text).contains("\"type\":\"TransferItem\"");
        assertThat(back).isEqualTo(cmd);
    }

    @Test
    void replyDeserializesToRightSubtype() {
        var reply = new WalletReply.HoldRejected(UUID.randomUUID(), UUID.randomUUID(), "not enough coins");

        WalletReply back = json.readValue(json.writeValueAsString(reply), WalletReply.class);

        assertThat(back).isInstanceOf(WalletReply.HoldRejected.class).isEqualTo(reply);
    }
}
