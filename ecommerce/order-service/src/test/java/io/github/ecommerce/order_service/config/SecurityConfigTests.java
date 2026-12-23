package io.github.ecommerce.order_service.config;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import java.time.Instant;
import java.util.Date;
import static org.junit.jupiter.api.Assertions.*;

class SecurityConfigTests {
    @Test
    void validatesSignatureIssuerAudienceAndExpiration() throws Exception {
        var signingKey = new RSAKeyGenerator(2048).generate();
        var wrongKey = new RSAKeyGenerator(2048).generate();
        var decoder = NimbusJwtDecoder.withPublicKey(signingKey.toRSAPublicKey()).validateType(false).build();
        decoder.setJwtValidator(SecurityConfig.tokenValidator("https://issuer.example", "ecommerce"));

        var valid = claims("https://issuer.example", "ecommerce", Instant.now().plusSeconds(120));
        assertEquals("customer", decoder.decode(sign(valid, signingKey)).getSubject());
        assertThrows(JwtException.class, () -> decoder.decode(sign(valid, wrongKey)));
        assertThrows(JwtException.class, () -> decoder.decode(sign(
            claims("https://other.example", "ecommerce", Instant.now().plusSeconds(120)), signingKey)));
        assertThrows(JwtException.class, () -> decoder.decode(sign(
            claims("https://issuer.example", "other-api", Instant.now().plusSeconds(120)), signingKey)));
        assertThrows(JwtException.class, () -> decoder.decode(sign(
            claims("https://issuer.example", "ecommerce", Instant.now().minusSeconds(120)), signingKey)));
    }

    private JWTClaimsSet claims(String issuer, String audience, Instant expires) {
        return new JWTClaimsSet.Builder().issuer(issuer).audience(audience)
            .subject("customer").claim("client_id", "shop").claim("scope", "orders.read")
            .expirationTime(Date.from(expires)).build();
    }

    private String sign(JWTClaimsSet claims, com.nimbusds.jose.jwk.RSAKey key) throws Exception {
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256)
            .type(new JOSEObjectType("at+jwt")).build(), claims);
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }
}
