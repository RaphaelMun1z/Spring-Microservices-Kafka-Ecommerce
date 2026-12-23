package io.github.ecommerce.customer_service.config;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import static org.junit.jupiter.api.Assertions.*;

class SecurityConfigTests {
    private static final String ISSUER = "https://issuer.example";
    private static final String AUDIENCE = "https://ecommerce.example.invalid/api";

    @Test
    void validatesSignedTokensForEachBuyerClientBeforeControllerAuthorization() throws Exception {
        RSAKey key = new RSAKeyGenerator(2048).generate();
        RSAKey otherKey = new RSAKeyGenerator(2048).generate();
        var decoder = NimbusJwtDecoder.withPublicKey(key.toRSAPublicKey()).validateType(false).build();
        decoder.setJwtValidator(SecurityConfig.tokenValidator(ISSUER, AUDIENCE));

        for (String client : List.of("ecommerce-bff", "mobile-shop")) {
            var valid = claims(client, ISSUER, AUDIENCE, Instant.now().plusSeconds(120));
            var decoded = decoder.decode(sign(valid, key));
            assertEquals(client, decoded.getClaimAsString("client_id"));
            assertEquals("buyer", decoded.getSubject());
            assertThrows(JwtException.class, () -> decoder.decode(sign(valid, otherKey)));
            assertThrows(JwtException.class, () -> decoder.decode(sign(
                claims(client, ISSUER, "https://other.example.invalid/api", Instant.now().plusSeconds(120)), key)));
            assertThrows(JwtException.class, () -> decoder.decode(sign(
                claims(client, "https://other-issuer.example", AUDIENCE, Instant.now().plusSeconds(120)), key)));
            assertThrows(JwtException.class, () -> decoder.decode(sign(
                claims(client, ISSUER, AUDIENCE, Instant.now().minusSeconds(120)), key)));
        }
    }

    private JWTClaimsSet claims(String client, String issuer, String audience, Instant expires) {
        return new JWTClaimsSet.Builder().issuer(issuer).audience(audience)
            .subject("buyer").claim("client_id", client).claim("scope", List.of("customers.read"))
            .expirationTime(Date.from(expires)).build();
    }

    private String sign(JWTClaimsSet claims, RSAKey key) throws Exception {
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256)
            .type(new JOSEObjectType("at+jwt")).build(), claims);
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }
}
