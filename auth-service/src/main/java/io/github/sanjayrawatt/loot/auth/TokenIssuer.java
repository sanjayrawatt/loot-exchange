package io.github.sanjayrawatt.loot.auth;

import com.nimbusds.jose.jwk.RSAKey;
import io.github.sanjayrawatt.loot.security.LootSecurity;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Component
class TokenIssuer {

    record Token(String accessToken, String tokenType, long expiresIn, String playerId, List<String> roles) {}

    private final JwtEncoder encoder;
    private final RSAKey signingKey;
    private final AuthProperties properties;

    TokenIssuer(JwtEncoder encoder, RSAKey signingKey, AuthProperties properties) {
        this.encoder = encoder;
        this.signingKey = signingKey;
        this.properties = properties;
    }

    Token issue(String playerId, String role) {
        Instant now = Instant.now();
        List<String> roles = List.of(role);
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(properties.issuer())
                .subject(playerId)
                .audience(List.of(LootSecurity.AUDIENCE))
                .issuedAt(now)
                .expiresAt(now.plus(properties.tokenTtl()))
                .id(UUID.randomUUID().toString())
                .claim(LootSecurity.ROLES_CLAIM, roles)
                .build();
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).keyId(signingKey.getKeyID()).build();
        String value = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new Token(value, "Bearer", properties.tokenTtl().toSeconds(), playerId, roles);
    }
}
