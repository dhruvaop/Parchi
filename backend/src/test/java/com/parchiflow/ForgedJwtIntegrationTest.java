package com.parchiflow;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.parchiflow.config.AppProperties;
import com.parchiflow.security.JwtService;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Tokens signed with the REAL server key but violating claim rules must still be rejected at the HTTP layer. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ForgedJwtIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired AppProperties props;

    private SecretKey key() {
        return Keys.hmacShaKeyFor(props.jwt().secret().getBytes(StandardCharsets.UTF_8));
    }

    private void expect401(String token) throws Exception {
        mvc.perform(get("/api/shop/me").header("Authorization", "Bearer " + token)).andExpect(status().isUnauthorized());
    }

    @Test
    void forgedClaimVariantsAre401ButTheValidOneWorks() throws Exception {
        JsonNode reg = TestData.register(mvc, TestData.registerBody(TestData.phone()));
        String uid = reg.get("user").get("id").asText();
        Date later = new Date(System.currentTimeMillis() + 60_000);

        // control: same shape, fully valid => 200
        String ok = Jwts.builder().subject(uid).claim("role", "SHOPKEEPER").audience().add(JwtService.AUD_SHOPKEEPER).and()
                .expiration(later).signWith(key(), Jwts.SIG.HS256).compact();
        mvc.perform(get("/api/shop/me").header("Authorization", "Bearer " + ok)).andExpect(status().isOk());

        // 1. missing exp
        expect401(Jwts.builder().subject(uid).claim("role", "SHOPKEEPER").signWith(key(), Jwts.SIG.HS256).compact());
        // 2. missing role
        expect401(Jwts.builder().subject(uid).expiration(later).signWith(key(), Jwts.SIG.HS256).compact());
        // 3. unknown roles
        for (String role : new String[] {"ADMIN", "CUSTOMER", "SUPERUSER"}) {
            expect401(Jwts.builder().subject(uid).claim("role", role).expiration(later).signWith(key(), Jwts.SIG.HS256).compact());
        }
        // 4. non-numeric / missing sub
        for (String sub : new String[] {"abc", "1 OR 1=1", "-1"}) {
            expect401(Jwts.builder().subject(sub).claim("role", "SHOPKEEPER").expiration(later).signWith(key(), Jwts.SIG.HS256).compact());
        }
        JwtBuilder noSub = Jwts.builder().claim("role", "SHOPKEEPER").expiration(later);
        expect401(noSub.signWith(key(), Jwts.SIG.HS256).compact());
        // 5. valid shape but user id that does not exist in the DB
        expect401(Jwts.builder().subject("999999999").claim("role", "SHOPKEEPER").expiration(later).signWith(key(), Jwts.SIG.HS256).compact());
        // 6. client-supplied shopId claim is irrelevant: still resolves to the DB shop of `sub`
        String withShopClaim = Jwts.builder().subject(uid).claim("role", "SHOPKEEPER").claim("shopId", 1)
                .audience().add(JwtService.AUD_SHOPKEEPER).and().expiration(later)
                .signWith(key(), Jwts.SIG.HS256).compact();
        mvc.perform(get("/api/shop/me").header("Authorization", "Bearer " + withShopClaim))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.id").value(reg.get("shop").get("id").asLong()));
    }
}
