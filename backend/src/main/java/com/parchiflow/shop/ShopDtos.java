package com.parchiflow.shop;

import com.parchiflow.auth.AuthDtos;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class ShopDtos {
    private ShopDtos() {}

    /** Strict allowlist of editable fields. `id`, `ownerUserId`, `shopId` etc. are rejected as unknown properties. */
    public record UpdateShopRequest(
            @NotBlank @Size(max = 120) @Pattern(regexp = AuthDtos.NO_CTRL, message = "must not contain control characters") String shopName,
            @NotBlank @Size(max = 60) String shopSlug,
            @Size(max = 20) String whatsappPhone,
            @Size(max = 255) @Pattern(regexp = AuthDtos.NO_CTRL, message = "must not contain control characters") String address,
            @NotBlank @Size(max = 10) String defaultLanguage,
            @Size(max = 100) String upiId) {}
}
