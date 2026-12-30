package com.servicedesk.core.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.servicedesk.core.config.ServiceDeskProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

@Service
public class JwtService {

    private static final Logger log = LoggerFactory.getLogger(JwtService.class);
    private static final int MIN_SECRET_BYTES = 32;

    private final ServiceDeskProperties.Jwt jwtProps;
    private final Clock clock;
    private final JwtEncoder jwtEncoder;
    private final JwtDecoder jwtDecoder;

    public JwtService(ServiceDeskProperties properties, Clock clock) {
        this.jwtProps = properties.getSecurity().getJwt();
        this.clock = clock;

        byte[] keyBytes = resolveKeyBytes(jwtProps);
        SecretKey secretKey = new SecretKeySpec(keyBytes, "HmacSHA256");

        this.jwtEncoder = new NimbusJwtEncoder(new ImmutableSecret<>(secretKey));

        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(secretKey)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        JwtTimestampValidator timestampValidator = new JwtTimestampValidator(Duration.ofSeconds(30));
        timestampValidator.setClock(clock);
        decoder.setJwtValidator(timestampValidator);
        this.jwtDecoder = decoder;
    }

    private byte[] resolveKeyBytes(ServiceDeskProperties.Jwt props) {
        String configured = props.getSecret();
        if (configured != null && !configured.isBlank()) {
            byte[] raw = configured.trim().getBytes(StandardCharsets.UTF_8);
            if (raw.length < MIN_SECRET_BYTES) {
                throw new IllegalStateException(
                        "JWT_SECRET deve possuir ao menos 32 bytes (256 bits) para assinatura HMAC-SHA256."
                );
            }
            return raw;
        }
        if (props.isEphemeralFallbackEnabled()) {
            log.info("Gerando chave JWT efêmera em memória (SecureRandom 256-bit) para perfil local/teste.");
            byte[] ephemeral = new byte[MIN_SECRET_BYTES];
            new SecureRandom().nextBytes(ephemeral);
            return ephemeral;
        }
        throw new IllegalStateException(
                "Variável de ambiente JWT_SECRET não configurada. Defina JWT_SECRET (>= 32 caracteres) no ambiente ou arquivo .env."
        );
    }

    public String generateToken(CustomUserDetails user) {
        Instant now = Instant.now(clock);
        Instant expiresAt = now.plus(Duration.ofHours(jwtProps.getExpirationHours()));

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(jwtProps.getIssuer())
                .issuedAt(now)
                .expiresAt(expiresAt)
                .subject(user.getEmail())
                .claim("uid", user.getId())
                .claim("role", user.getRole().name())
                .claim("name", user.getName())
                .build();

        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    public Optional<String> validateAndExtractSubject(String token) {
        try {
            Jwt decoded = jwtDecoder.decode(token);
            String subject = decoded.getSubject();
            return (subject == null || subject.isBlank()) ? Optional.empty() : Optional.of(subject);
        } catch (JwtException | IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    public long getExpirationSeconds() {
        return Duration.ofHours(jwtProps.getExpirationHours()).toSeconds();
    }
}
