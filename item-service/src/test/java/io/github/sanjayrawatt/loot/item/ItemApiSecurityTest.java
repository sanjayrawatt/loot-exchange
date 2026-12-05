package io.github.sanjayrawatt.loot.item;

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
class ItemApiSecurityTest {

    @Autowired
    private MockMvcTester mvc;

    private static RequestPostProcessor player(String id) {
        return jwt().jwt(j -> j.subject(id)).authorities(new SimpleGrantedAuthority("ROLE_PLAYER"));
    }

    private static RequestPostProcessor admin() {
        return jwt().jwt(j -> j.subject("admin")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    }

    private static final String TYPE = """
            {"name":"Frost Bow","rarity":"EPIC"}
            """;

    private static final String MINT = """
            {"typeId":"frost-bow","ownerId":"alice"}
            """;

    @Test
    void onlyAdminCanCreateTypesAndMintItems() {
        assertThat(mvc.put().uri("/item-types/frost-bow").with(player("alice"))
                .contentType(MediaType.APPLICATION_JSON).content(TYPE)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.put().uri("/item-types/frost-bow").with(admin())
                .contentType(MediaType.APPLICATION_JSON).content(TYPE)).hasStatusOk();

        assertThat(mvc.post().uri("/items").with(player("alice"))
                .contentType(MediaType.APPLICATION_JSON).content(MINT)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.post().uri("/items").contentType(MediaType.APPLICATION_JSON).content(MINT))
                .hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.post().uri("/items").with(admin())
                .contentType(MediaType.APPLICATION_JSON).content(MINT)).hasStatus(HttpStatus.CREATED);
    }

    @Test
    void catalogIsPublicAndInventoriesNeedLogin() {
        assertThat(mvc.get().uri("/item-types")).hasStatusOk();
        assertThat(mvc.get().uri("/players/alice/items")).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.get().uri("/players/alice/items").with(player("bob"))).hasStatusOk();
        assertThat(mvc.get().uri("/actuator/health")).hasStatusOk();
    }
}
