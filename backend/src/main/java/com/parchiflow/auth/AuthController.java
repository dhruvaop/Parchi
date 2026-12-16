package com.parchiflow.auth;

import com.parchiflow.auth.AuthDtos.AuthResponse;
import com.parchiflow.auth.AuthDtos.CustomerAuthResponse;
import com.parchiflow.auth.AuthDtos.CustomerLoginRequest;
import com.parchiflow.auth.AuthDtos.CustomerRegisterRequest;
import com.parchiflow.auth.AuthDtos.LoginRequest;
import com.parchiflow.auth.AuthDtos.RefreshResponse;
import com.parchiflow.auth.AuthDtos.RegisterRequest;
import com.parchiflow.web.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService auth;
    private final CustomerService customers;
    private final RefreshTokenService refresh;

    public AuthController(AuthService auth, CustomerService customers, RefreshTokenService refresh) {
        this.auth = auth;
        this.customers = customers;
        this.refresh = refresh;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse register(@Valid @RequestBody RegisterRequest body, HttpServletRequest req, HttpServletResponse res) {
        AuthResponse out = auth.register(body, req.getRemoteAddr());
        stamp(res, refresh.issueFamily(out.user().id(), out.shop().id()));
        return out;
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest body, HttpServletRequest req, HttpServletResponse res) {
        AuthResponse out = auth.login(body, req.getRemoteAddr());
        stamp(res, refresh.issueFamily(out.user().id(), out.shop().id()));
        return out;
    }

    @PostMapping("/customer/register")
    @ResponseStatus(HttpStatus.CREATED)
    public CustomerAuthResponse registerCustomer(@Valid @RequestBody CustomerRegisterRequest body, HttpServletRequest req, HttpServletResponse res) {
        CustomerAuthResponse out = customers.register(body, req.getRemoteAddr());
        stamp(res, refresh.issueFamily(out.user().id(), null));
        return out;
    }

    @PostMapping("/customer/login")
    public CustomerAuthResponse loginCustomer(@Valid @RequestBody CustomerLoginRequest body, HttpServletRequest req, HttpServletResponse res) {
        CustomerAuthResponse out = customers.login(body, req.getRemoteAddr());
        stamp(res, refresh.issueFamily(out.user().id(), null));
        return out;
    }

    /** Cookie + Origin (see CsrfOriginFilter). Rotates the refresh token. */
    @PostMapping("/refresh")
    public RefreshResponse refresh(HttpServletRequest req, HttpServletResponse res) {
        String raw = RefreshCookie.read(req);
        if (raw == null) throw new ApiException(HttpStatus.UNAUTHORIZED, "Authentication required");
        try {
            String xsrf = RefreshCookie.readXsrf(req);
            var issued = refresh.rotate(raw, xsrf);
            if (issued.isEmpty()) {
                RefreshCookie.clear(res);
                throw new ApiException(HttpStatus.UNAUTHORIZED, "Authentication required");
            }
            RefreshCookie.write(res, issued.get().rawToken());
            RefreshCookie.writeXsrf(res, xsrf);
            return issued.get().body();
        } catch (ApiException ex) {
            RefreshCookie.clear(res);
            throw ex;
        }
    }

    /** Revokes the refresh-token family and clears the cookie. */
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest req, HttpServletResponse res) {
        refresh.logout(RefreshCookie.read(req));
        RefreshCookie.clear(res);
    }

    private static void stamp(HttpServletResponse res, RefreshTokenService.Fresh fresh) {
        RefreshCookie.write(res, fresh.refreshRaw());
        RefreshCookie.writeXsrf(res, fresh.xsrfRaw());
    }
}
