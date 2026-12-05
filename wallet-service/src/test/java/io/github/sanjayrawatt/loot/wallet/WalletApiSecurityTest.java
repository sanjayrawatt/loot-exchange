package io.github.sanjayrawatt.loot.wallet;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class WalletApiSecurityTest {

    @Autowired
    private MockMvcTester mvc;

    private static RequestPostProcessor player(String id) {
        return jwt().jwt(j -> j.subject(id)).authorities(new SimpleGrantedAuthority("ROLE_PLAYER"));
    }

    private static RequestPostProcessor admin() {
        return jwt().jwt(j -> j.subject("admin")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    }

    private static final String COINS = """
            {"available":5000}
            """;

    @Test
    void onlyAdminCanSetCoins() {
        assertThat(mvc.put().uri("/wallets/carol").with(player("carol"))
                .contentType(MediaType.APPLICATION_JSON).content(COINS)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.put().uri("/wallets/carol").with(admin())
                .contentType(MediaType.APPLICATION_JSON).content(COINS)).hasStatusOk();
    }

    @Test
    void playersSeeOnlyTheirOwnWalletAndLedger() {
        mvc.put().uri("/wallets/dave").with(admin()).contentType(MediaType.APPLICATION_JSON).content(COINS).exchange();

        assertThat(mvc.get().uri("/wallets/dave").with(player("dave")))
                .hasStatusOk().bodyJson().extractingPath("$.available").isEqualTo(5000);
        assertThat(mvc.get().uri("/wallets/dave").with(player("mallory"))).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.get().uri("/wallets/dave/ledger").with(player("mallory"))).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.get().uri("/wallets/market-fees").with(player("mallory"))).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.get().uri("/wallets/dave").with(admin())).hasStatusOk();
        assertThat(mvc.get().uri("/wallets/dave")).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void aPlayerWithoutAWalletHasZeroCoins() {
        assertThat(mvc.get().uri("/wallets/newcomer").with(player("newcomer")))
                .hasStatusOk().bodyJson().extractingPath("$.available").isEqualTo(0);
    }
}
