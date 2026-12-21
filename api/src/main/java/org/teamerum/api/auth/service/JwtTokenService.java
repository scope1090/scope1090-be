package org.teamerum.api.auth.service;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;

@Service
public class JwtTokenService {

    private static final int MIN_SECRET_BYTES = 32;
    private static final String ROLE_CLAIM = "role";

    private final String secret;
    private final String issuer;
    private final Duration accessTtl;
    private final Clock clock;
    private Codec codec;

    public JwtTokenService(
            @Value("${auth.jwt-secret:}") String secret,
            @Value("${auth.issuer:scope1090}") String issuer,
            @Value("${auth.access-ttl-ms:900000}") long accessTtlMs,
            Clock clock) {
        this.secret = secret;
        this.issuer = issuer;
        this.accessTtl = Duration.ofMillis(accessTtlMs);
        this.clock = clock;
    }

    public AccessToken issue(long userId, String role) {
        Instant now = clock.instant();
        JwtClaimsSet claims =
                JwtClaimsSet.builder()
                        .issuer(issuer)
                        .subject(Long.toString(userId))
                        .issuedAt(now)
                        .expiresAt(now.plus(accessTtl))
                        .claim(ROLE_CLAIM, role)
                        .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String token =
                codec().encoder().encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new AccessToken(token, accessTtl.toSeconds());
    }

    public VerifiedToken verify(String token) {
        Codec codec = codec();
        try {
            Jwt jwt = codec.decoder().decode(token);
            String role = jwt.getClaimAsString(ROLE_CLAIM);
            if (role == null) {
                throw new InvalidTokenException();
            }
            return new VerifiedToken(Long.parseLong(jwt.getSubject()), role);
        } catch (JwtException | IllegalArgumentException e) {
            throw new InvalidTokenException();
        }
    }

    private synchronized Codec codec() {
        if (codec == null) {
            codec = buildCodec();
        }
        return codec;
    }

    private Codec buildCodec() {
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    "JWT_SECRET(auth.jwt-secret)은 " + MIN_SECRET_BYTES + "바이트 이상이어야 합니다");
        }
        SecretKey key = new SecretKeySpec(bytes, "HmacSHA256");
        NimbusJwtDecoder decoder =
                NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        JwtTimestampValidator timestamp = new JwtTimestampValidator(Duration.ZERO);
        timestamp.setClock(clock);
        decoder.setJwtValidator(
                new DelegatingOAuth2TokenValidator<>(timestamp, new JwtIssuerValidator(issuer)));
        return new Codec(new NimbusJwtEncoder(new ImmutableSecret<>(key)), decoder);
    }

    private record Codec(JwtEncoder encoder, JwtDecoder decoder) {}
}
