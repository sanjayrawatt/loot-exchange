package io.github.sanjayrawatt.loot.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LootSecurityTest {

    private static Jwt jwt(String subject, Object roles) {
        return Jwt.withTokenValue("t").header("alg", "RS256").subject(subject)
                .claim(LootSecurity.ROLES_CLAIM, roles)
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
    }

    @Test
    void rolesClaimBecomesRoleAuthoritiesAndSubjectIsTheName() {
        var auth = LootSecurity.jwtAuthenticationConverter().convert(jwt("alice", List.of("ADMIN")));

        assertThat(auth.getName()).isEqualTo("alice");
        assertThat(auth.getAuthorities()).extracting(GrantedAuthority::getAuthority).contains("ROLE_ADMIN");
    }

    @Test
    void scopeLikeClaimsGiveNoRoles() {
        var auth = LootSecurity.jwtAuthenticationConverter().convert(jwt("bob", List.of()));

        assertThat(auth.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .noneMatch(a -> a.startsWith("ROLE_"));
    }
}
