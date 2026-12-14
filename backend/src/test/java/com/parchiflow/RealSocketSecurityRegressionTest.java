package com.parchiflow;

import static org.assertj.core.api.Assertions.assertThat;

import com.parchiflow.security.RateLimiter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

/**
 * Real TCP sockets (not MockMvc) against the embedded Tomcat, with the production default limits.
 * Regression tests for: B1 rate-limit bypass via percent-encoded paths, B2 16 KB cap bypass via chunked form PUT.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.rate-limit.auth-per-minute=10",
        "app.rate-limit.public-parchi-per-ip=20",
        "app.rate-limit.public-parchi-per-shop=60"})
@ActiveProfiles("test")
class RealSocketSecurityRegressionTest {

    @LocalServerPort int port;
    @Autowired RateLimiter limiter;

    @BeforeEach
    void reset() {
        limiter.reset();
    }

    record Resp(int status, String raw) {}

    /** Sends a raw HTTP/1.1 request (exact request-target bytes preserved) and reads until the server closes. */
    private Resp send(String head, byte[] body, boolean chunked) throws IOException {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", port), 5000);
            s.setSoTimeout(15000);
            OutputStream out = s.getOutputStream();
            out.write(head.getBytes(StandardCharsets.ISO_8859_1));
            if (chunked) {
                for (int off = 0; off < body.length; off += 4096) {
                    int n = Math.min(4096, body.length - off);
                    out.write((Integer.toHexString(n) + "\r\n").getBytes(StandardCharsets.ISO_8859_1));
                    out.write(body, off, n);
                    out.write("\r\n".getBytes(StandardCharsets.ISO_8859_1));
                }
                out.write("0\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
            } else if (body != null) {
                out.write(body);
            }
            out.flush();
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            InputStream in = s.getInputStream();
            byte[] b = new byte[8192];
            try {
                int n;
                while ((n = in.read(b)) != -1) buf.write(b, 0, n);
            } catch (IOException ignored) {
                // server may reset after rejecting an oversized body; whatever was received still carries the status
            }
            String raw = buf.toString(StandardCharsets.ISO_8859_1);
            int status = raw.startsWith("HTTP/1.") ? Integer.parseInt(raw.substring(9, 12)) : -1;
            return new Resp(status, raw);
        }
    }

    private Resp postJson(String target, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        String head = "POST " + target + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n"
                + "Content-Type: application/json\r\nContent-Length: " + body.length + "\r\n\r\n";
        return send(head, body, false);
    }

    @Test
    void plainLoginReachesHandlerOverRealSocket() throws IOException {
        assertThat(postJson("/api/auth/login", "{\"identifier\":\"7000000000\",\"password\":\"whatever-1234\"}").status())
                .isEqualTo(401);
    }

    @Test
    void percentEncodedLoginPathIsRateLimited() throws IOException {
        String body = "{\"identifier\":\"7000000000\",\"password\":\"whatever-1234\"}";
        // Encoded and plain spellings must share ONE bucket: 5 + 5 = 10 allowed, the 11th is limited.
        for (int i = 0; i < 5; i++) assertThat(postJson("/api/auth/login", body).status()).isEqualTo(401);
        for (int i = 0; i < 5; i++) assertThat(postJson("/api/auth/log%69n", body).status()).isEqualTo(401);
        Resp limited = postJson("/api/auth/log%69n", body);
        assertThat(limited.status()).isEqualTo(429);
        assertThat(limited.raw()).containsIgnoringCase("Retry-After:");
        assertThat(postJson("/api/auth/login", body).status()).isEqualTo(429);
        assertThat(postJson("/api/auth/%6Cogin", body).status()).isEqualTo(429);
    }

    @Test
    void percentEncodedRegisterPathIsRateLimited() throws IOException {
        for (int i = 0; i < 10; i++) postJson("/api/auth/reg%69ster", "{}");
        assertThat(postJson("/api/auth/reg%69ster", "{}").status()).isEqualTo(429);
        assertThat(postJson("/api/auth/register", "{}").status()).isEqualTo(429);
    }

    @Test
    void percentEncodedPublicParchiPathIsRateLimited() throws IOException {
        String body = "{\"customerName\":\"A\",\"lines\":[{\"requestedType\":\"COUNT\",\"requestedQty\":1,\"requestedUnit\":\"PCS\",\"rawLineText\":\"x\"}]}";
        for (int i = 0; i < 10; i++) postJson("/api/public/shops/no-such-shop/parchis", body);
        for (int i = 0; i < 10; i++) postJson("/api/public/shops/no-such-shop/parch%69s", body);
        Resp limited = postJson("/api/public/shops/no-such-shop/parch%69s", body);
        assertThat(limited.status()).isEqualTo(429);
        assertThat(limited.raw()).containsIgnoringCase("Retry-After:");
        assertThat(postJson("/api/public/shops/no-such-shop/parchis", body).status()).isEqualTo(429);
    }

    @Test
    void percentEncodedParsePathIsRateLimited() throws IOException {
        String body = "{\"rawText\":\"1 kg atta\"}";
        for (int i = 0; i < 10; i++) postJson("/api/public/shops/no-such-shop/parchis/parse", body);
        for (int i = 0; i < 10; i++) postJson("/api/public/shops/no-such-shop/parchis/p%61rse", body);
        Resp limited = postJson("/api/public/shops/no-such-shop/parchis/p%61rse", body);
        assertThat(limited.status()).isEqualTo(429);
        assertThat(postJson("/api/public/shops/no-such-shop/parchis/parse", body).status()).isEqualTo(429);
        // submit bucket is separate from the parse bucket
        assertThat(postJson("/api/public/shops/no-such-shop/parchis", "{}").status()).isEqualTo(400);
    }

    private Resp chunkedForm(String method, String target, int bytes) throws IOException {
        byte[] body = ("a=" + "x".repeat(bytes)).getBytes(StandardCharsets.US_ASCII);
        String head = method + " " + target + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n"
                + "Content-Type: application/x-www-form-urlencoded\r\nTransfer-Encoding: chunked\r\n\r\n";
        return send(head, body, true);
    }

    @Test
    void oversizedChunkedFormPutPatchDeleteAreRejectedWithoutAuth() throws IOException {
        for (String m : new String[] {"PUT", "PATCH", "DELETE"}) {
            Resp r = chunkedForm(m, "/api/rate-card/1", 70_000);
            assertThat(r.status()).as(m + " 70KB chunked form body").isIn(401, 413);
        }
        Resp over16k = chunkedForm("PUT", "/api/rate-card/1", 17_000);
        assertThat(over16k.status()).isIn(401, 413);
    }

    /**
     * Streams >64 KB of a chunked form body and deliberately never sends the terminating 0-chunk.
     * If anything buffers the body before the cap (the old FormContentFilter did), the server keeps waiting for the
     * end of the body and no response arrives. With the fix the server answers (401/413) promptly.
     */
    @Test
    void unterminatedOversizedChunkedFormBodyIsAnsweredWithoutWaitingForEndOfBody() throws IOException {
        for (String m : new String[] {"PUT", "PATCH", "DELETE"}) {
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress("127.0.0.1", port), 5000);
                s.setSoTimeout(5000);
                OutputStream out = s.getOutputStream();
                out.write((m + " /api/rate-card/1 HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n"
                        + "Content-Type: application/x-www-form-urlencoded\r\nTransfer-Encoding: chunked\r\n\r\n")
                        .getBytes(StandardCharsets.ISO_8859_1));
                byte[] chunk = ("a=" + "x".repeat(4094)).getBytes(StandardCharsets.US_ASCII);
                for (int i = 0; i < 20; i++) { // 80 KB, no final 0-chunk
                    out.write("1000\r\n".getBytes(StandardCharsets.ISO_8859_1));
                    out.write(chunk);
                    out.write("\r\n".getBytes(StandardCharsets.ISO_8859_1));
                }
                out.flush();
                byte[] b = new byte[4096];
                int n;
                try {
                    n = s.getInputStream().read(b);
                } catch (IOException e) {
                    n = -1;
                }
                String raw = n > 0 ? new String(b, 0, n, StandardCharsets.ISO_8859_1) : "";
                assertThat(raw).as(m + " must be answered before the body ends").startsWith("HTTP/1.");
                assertThat(Integer.parseInt(raw.substring(9, 12))).isIn(401, 413);
            }
        }
    }

    @Test
    void oversizedFormPutWithContentLengthIs413() throws IOException {
        byte[] body = ("a=" + "x".repeat(70_000)).getBytes(StandardCharsets.US_ASCII);
        String head = "PUT /api/rate-card/1 HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n"
                + "Content-Type: application/x-www-form-urlencoded\r\nContent-Length: " + body.length + "\r\n\r\n";
        assertThat(send(head, body, false).status()).isEqualTo(413);
    }
}
