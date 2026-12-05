package io.github.sanjayrawatt.loot.auth;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import io.github.sanjayrawatt.loot.security.LootSecurity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "auth.private-key-location=file:target/test-keys/jwt.pem",
        "auth.admin-password=admin-test-password"
})
@AutoConfigureMockMvc
class AuthFlowTest {

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JsonMapper json;

    @LocalServerPort
    private int port;

    private static String newPlayerId() {
        return "p" + UUID.randomUUID().toString().substring(0, 12);
    }

    private MvcTestResult post(String path, String playerId, String password) {
        return mvc.post().uri(path).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"playerId":"%s","password":"%s"}
                        """.formatted(playerId, password))
                .exchange();
    }

    private String token(MvcTestResult result) {
        return json.readTree(result.getResponse().getContentAsByteArray()).get("accessToken").asString();
    }

    @Test
    void signupTokenVerifiesAgainstPublishedJwks() {
        String id = newPlayerId();
        MvcTestResult signup = post("/auth/signup", id, "correct-horse");
        assertThat(signup).hasStatus(HttpStatus.CREATED);

        Jwt jwt = NimbusJwtDecoder.withJwkSetUri("http://localhost:" + port + AuthController.JWKS_PATH).build()
                .decode(token(signup));

        assertThat(jwt.getSubject()).isEqualTo(id);
        assertThat(jwt.getIssuer()).hasToString("http://localhost:8084");
        assertThat(jwt.getAudience()).containsExactly(LootSecurity.AUDIENCE);
        assertThat(jwt.getClaimAsStringList(LootSecurity.ROLES_CLAIM)).containsExactly(LootSecurity.PLAYER);
        assertThat(jwt.getHeaders()).containsEntry("alg", "RS256").containsKey("kid");
        assertThat(mvc.get().uri("/auth/me").header("Authorization", "Bearer " + token(signup)))
                .hasStatusOk().bodyJson().extractingPath("$.playerId").isEqualTo(id);
    }

    @Test
    void jwksHasOnlyThePublicKey() {
        assertThat(mvc.get().uri(AuthController.JWKS_PATH))
                .hasStatusOk()
                .bodyJson()
                .satisfies(body -> assertThat(body.getJson()).contains("\"n\"", "\"e\"").doesNotContain("\"d\"", "\"p\"", "\"q\""));
    }

    @Test
    void loginChecksThePassword() {
        String id = newPlayerId();
        post("/auth/signup", id, "correct-horse");

        assertThat(post("/auth/login", id, "correct-horse")).hasStatusOk();
        assertThat(post("/auth/login", id, "wrong-horse")).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(post("/auth/login", newPlayerId(), "correct-horse")).hasStatus(HttpStatus.UNAUTHORIZED)
                .bodyJson().extractingPath("$.detail").isEqualTo("wrong player id or password");
    }

    @Test
    void takenReservedAndInvalidIdsAreRejected() {
        String id = newPlayerId();
        post("/auth/signup", id, "correct-horse");

        assertThat(post("/auth/signup", id, "other-password")).hasStatus(HttpStatus.CONFLICT);
        assertThat(post("/auth/signup", "market-fees", "correct-horse")).hasStatus(HttpStatus.CONFLICT);
        assertThat(post("/auth/signup", "admin", "correct-horse")).hasStatus(HttpStatus.CONFLICT);
        assertThat(post("/auth/signup", "Alice", "correct-horse")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(post("/auth/signup", newPlayerId(), "short")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void adminIsCreatedFromConfigWithAdminRole() {
        MvcTestResult login = post("/auth/login", "admin", "admin-test-password");
        assertThat(login).hasStatusOk().bodyJson().extractingPath("$.roles[0]").isEqualTo(LootSecurity.ADMIN);
    }

    @Test
    void tokensSignedWithAnotherKeyOrUnsignedAreRejected() throws Exception {
        var claims = new JWTClaimsSet.Builder().subject("admin").issuer("http://localhost:8084")
                .audience(LootSecurity.AUDIENCE).claim(LootSecurity.ROLES_CLAIM, List.of(LootSecurity.ADMIN))
                .expirationTime(Date.from(Instant.now().plusSeconds(600))).build();
        var forged = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        forged.sign(new RSASSASigner(new RSAKeyGenerator(2048).generate()));
        String unsigned = new com.nimbusds.jwt.PlainJWT(claims).serialize();

        assertThat(mvc.get().uri("/auth/me").header("Authorization", "Bearer " + forged.serialize()))
                .hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.get().uri("/auth/me").header("Authorization", "Bearer " + unsigned))
                .hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.get().uri("/auth/me")).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void concurrentSignupsForOneIdLetExactlyOneWin() throws Exception {
        String id = newPlayerId();
        int racers = 20;
        var start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < racers; i++) {
                String password = "password-" + i;
                results.add(pool.submit(() -> {
                    start.await();
                    try {
                        return post("/auth/signup", id, password).getResponse().getStatus();
                    } catch (IllegalStateException unhandled) {
                        return 500;
                    }
                }));
            }
            start.countDown();
        }
        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> r : results) {
            statuses.add(r.get());
        }

        assertThat(statuses).filteredOn(s -> s == 201).hasSize(1);
        assertThat(statuses).filteredOn(s -> s == 409).hasSize(racers - 1);
        long passwordsThatWork = java.util.stream.IntStream.range(0, racers)
                .filter(i -> post("/auth/login", id, "password-" + i).getResponse().getStatus() == 200)
                .count();
        assertThat(passwordsThatWork).isEqualTo(1);
    }
}
