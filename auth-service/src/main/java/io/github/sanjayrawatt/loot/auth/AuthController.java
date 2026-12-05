package io.github.sanjayrawatt.loot.auth;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import io.github.sanjayrawatt.loot.auth.AccountService.InvalidCredentialsException;
import io.github.sanjayrawatt.loot.auth.AccountService.InvalidPasswordException;
import io.github.sanjayrawatt.loot.auth.AccountService.PlayerIdTakenException;
import io.github.sanjayrawatt.loot.auth.TokenIssuer.Token;
import io.github.sanjayrawatt.loot.security.LootSecurity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@RestController
class AuthController {

    static final String JWKS_PATH = "/.well-known/jwks.json";

    record SignupRequest(@NotBlank @Pattern(regexp = "[a-z0-9][a-z0-9_-]{2,31}") String playerId,
                         @NotBlank @Size(min = 8, max = 72) String password) {}

    record LoginRequest(@NotBlank @Size(max = 64) String playerId, @NotBlank @Size(max = 128) String password) {}

    record Me(String playerId, List<String> roles) {}

    private final AccountService accounts;
    private final Map<String, Object> jwks;

    AuthController(AccountService accounts, RSAKey signingKey) {
        this.accounts = accounts;
        this.jwks = new JWKSet(signingKey.toPublicJWK()).toJSONObject();
    }

    @PostMapping("/auth/signup")
    ResponseEntity<Token> signup(@Valid @RequestBody SignupRequest request) {
        Token token = accounts.signup(request.playerId(), request.password());
        return ResponseEntity.created(URI.create("/players/" + token.playerId())).body(token);
    }

    @PostMapping("/auth/login")
    Token login(@Valid @RequestBody LoginRequest request) {
        return accounts.login(request.playerId(), request.password());
    }

    @GetMapping("/auth/me")
    Me me(@AuthenticationPrincipal Jwt jwt) {
        return new Me(jwt.getSubject(), jwt.getClaimAsStringList(LootSecurity.ROLES_CLAIM));
    }

    @GetMapping(JWKS_PATH)
    ResponseEntity<Map<String, Object>> jwks() {
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic()).body(jwks);
    }

    @ExceptionHandler(PlayerIdTakenException.class)
    ProblemDetail taken(PlayerIdTakenException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    ProblemDetail invalidCredentials(InvalidCredentialsException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, e.getMessage());
    }

    @ExceptionHandler(InvalidPasswordException.class)
    ProblemDetail invalidPassword(InvalidPasswordException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }
}
