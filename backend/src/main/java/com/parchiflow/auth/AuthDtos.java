package com.parchiflow.auth;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class AuthDtos {
    private AuthDtos() {}

    /** No control characters (newlines etc.) in free-text names. */
    public static final String NO_CTRL = "^[^\\p{Cntrl}]*$";

    public record RegisterRequest(
            @JsonAlias("mobile") @Size(max = 20) String phone,
            @Size(max = 160) String email,
            @NotBlank @Size(min = 8, max = 72) String password,
            @NotBlank @Size(max = 120) @Pattern(regexp = NO_CTRL, message = "must not contain control characters") String ownerName,
            @NotBlank @Size(max = 120) @Pattern(regexp = NO_CTRL, message = "must not contain control characters") String shopName,
            @Size(max = 60) String shopSlug,
            @JsonAlias("whatsappNumber") @Size(max = 20) String whatsappPhone) {}

    public record LoginRequest(
            @JsonAlias("mobile") @NotBlank @Size(max = 160) String identifier,
            @NotBlank @Size(max = 72) String password) {}

    public record UserDto(long id, String ownerName, String phone, String email, String role) {}

    public record ShopDto(long id, String shopName, String shopSlug, String whatsappPhone, String address, String defaultLanguage, String upiId,
                          String roundOffMode, java.math.BigDecimal varianceThresholdPct) {}

    public record AuthResponse(String accessToken, long expiresInSeconds, UserDto user, ShopDto shop) {}

    /** shop is null for a customer session. The access token is not the cookie. */
    public record RefreshResponse(String accessToken, long expiresInSeconds, String role, UserDto user, ShopDto shop) {}

    public record CustomerRegisterRequest(
            @NotBlank @Size(max = 120) @Pattern(regexp = NO_CTRL, message = "must not contain control characters") String name,
            @NotBlank @Size(max = 20) String phone,
            @NotBlank @Size(min = 8, max = 72) String password) {}

    public record CustomerLoginRequest(
            @NotBlank @Size(max = 20) String phone,
            @NotBlank @Size(max = 72) String password) {}

    public record CustomerAuthResponse(String accessToken, long expiresInSeconds, UserDto user) {}

    public record CustomerParchi(long parchiId, String shopName, String shopSlug, String status,
                                 java.math.BigDecimal estimatedTotal, java.math.BigDecimal finalPayable,
                                 java.time.OffsetDateTime createdAt) {}
}
