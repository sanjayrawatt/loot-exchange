package io.github.sanjayrawatt.loot.auth;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.FileSystemResource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SigningKeysTest {

    @Test
    void keyIsCreatedOnceThenReusedAcrossRestarts(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("keys/jwt.pem");

        var first = SigningKeys.load(new FileSystemResource(file), true);
        var second = SigningKeys.load(new FileSystemResource(file), true);

        assertThat(second.getKeyID()).isEqualTo(first.getKeyID());
        assertThat(second.toRSAPublicKey()).isEqualTo(first.toRSAPublicKey());
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file))).isEqualTo("rw-------");
    }

    @Test
    void missingKeyFailsWhenCreationIsOff(@TempDir Path dir) {
        assertThatThrownBy(() -> SigningKeys.load(new FileSystemResource(dir.resolve("none.pem")), false))
                .isInstanceOf(IllegalStateException.class);
    }
}
