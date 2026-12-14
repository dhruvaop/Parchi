package com.parchiflow.security;

import com.parchiflow.web.ErrorResponses;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Hard 16 KB cap on request bodies (POST/PUT/PATCH/DELETE). Declared Content-Length over the cap is rejected immediately with 413;
 * chunked / lying clients are cut off by a counting stream the moment they pass the cap (before JSON parsing completes).
 */
public class BodySizeLimitFilter extends OncePerRequestFilter {

    public static final long MAX_BYTES = 16_384;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        String m = req.getMethod();
        return !("POST".equals(m) || "PUT".equals(m) || "PATCH".equals(m) || "DELETE".equals(m));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        if (req.getContentLengthLong() > MAX_BYTES) {
            ErrorResponses.write(req, res, HttpStatus.PAYLOAD_TOO_LARGE, "Request body too large (max 16 KB)");
            return;
        }
        try {
            chain.doFilter(new Limited(req), res);
        } catch (IOException | ServletException | RuntimeException e) {
            // Body reader further down the chain hit the counting cap (e.g. wrapped by the container or security layer).
            if (causedByTooLarge(e) && !res.isCommitted()) {
                ErrorResponses.write(req, res, HttpStatus.PAYLOAD_TOO_LARGE, "Request body too large (max 16 KB)");
                return;
            }
            throw e;
        }
    }

    private static boolean causedByTooLarge(Throwable t) {
        for (int i = 0; t != null && i < 20; i++, t = t.getCause()) {
            if (t instanceof PayloadTooLargeException) {
                return true;
            }
        }
        return false;
    }

    private static final class Limited extends HttpServletRequestWrapper {
        private ServletInputStream stream;

        Limited(HttpServletRequest request) {
            super(request);
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (stream == null) {
                stream = new Counting(super.getInputStream());
            }
            return stream;
        }

        @Override
        public BufferedReader getReader() throws IOException {
            String enc = getCharacterEncoding();
            Charset cs = enc == null ? StandardCharsets.UTF_8 : Charset.forName(enc);
            return new BufferedReader(new InputStreamReader(getInputStream(), cs));
        }
    }

    private static final class Counting extends ServletInputStream {
        private final ServletInputStream in;
        private long count;

        Counting(ServletInputStream in) {
            this.in = in;
        }

        private void add(long n) throws IOException {
            if (n > 0) {
                count += n;
                if (count > MAX_BYTES) {
                    throw new PayloadTooLargeException();
                }
            }
        }

        @Override
        public int read() throws IOException {
            int b = in.read();
            if (b >= 0) add(1);
            return b;
        }

        @Override
        public int read(byte[] buf, int off, int len) throws IOException {
            int n = in.read(buf, off, len);
            add(n);
            return n;
        }

        @Override
        public boolean isFinished() {
            return in.isFinished();
        }

        @Override
        public boolean isReady() {
            return in.isReady();
        }

        @Override
        public void setReadListener(ReadListener l) {
            in.setReadListener(l);
        }
    }
}
