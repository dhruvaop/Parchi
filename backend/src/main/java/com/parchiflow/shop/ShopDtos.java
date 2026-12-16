package com.parchiflow.shop;

import com.parchiflow.auth.AuthDtos;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import java.math.BigDecimal;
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
            @Size(max = 100) String upiId,
            @Pattern(regexp = "NONE|NEAREST_RUPEE|FLOOR_RUPEE", message = "must be NONE, NEAREST_RUPEE or FLOOR_RUPEE") String roundOffMode,
            @DecimalMin("0.00") @DecimalMax("100.00") @Digits(integer = 3, fraction = 2) BigDecimal varianceThresholdPct) {}
}
