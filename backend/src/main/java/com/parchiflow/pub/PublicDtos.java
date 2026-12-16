package com.parchiflow.pub;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.parchiflow.auth.AuthDtos;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

public final class PublicDtos {
    private PublicDtos() {}

    public record PublicItem(long id, String canonicalName, List<String> aliases, String baseUnit, BigDecimal ratePerBaseUnit,
                             @JsonProperty("isLoose") boolean isLoose, boolean inStock) {}

    /** Deliberately excludes internal ids, owner, and variance thresholds. upiId is display-only. */
    public record PublicShop(String shopSlug, String shopName, String whatsappNumber, String address, String upiId, String roundOffMode,
                             String defaultLanguage, List<PublicItem> items) {}

    public record GuestLineRequest(
            @jakarta.validation.constraints.Min(1) Long rateCardItemId,
            @Size(max = 120) @Pattern(regexp = AuthDtos.NO_CTRL, message = "must not contain control characters") String rawLineText,
            @NotBlank @Size(max = 12) String requestedType,
            @NotNull @DecimalMin("0.001") @DecimalMax("10000") @Digits(integer = 5, fraction = 3) BigDecimal requestedQty,
            @NotBlank @Size(max = 8) String requestedUnit) {}

    public record CreateGuestParchiRequest(
            @NotBlank @Size(max = 80) @Pattern(regexp = AuthDtos.NO_CTRL, message = "must not contain control characters") String customerName,
            @Size(max = 20) String customerPhone,
            @Size(max = 2000) String rawParchiText,
            @NotEmpty @Size(max = 50, message = "at most 50 lines per parchi") List<@Valid @NotNull GuestLineRequest> lines) {}

    public record GuestLine(long id, Long rateCardItemId, String canonicalName, String rawLineText, String requestedType,
                            BigDecimal requestedQty, String requestedUnit, BigDecimal unitRateSnapshot,
                            BigDecimal estimatedLineTotal, String lineStatus, BigDecimal actualQty, BigDecimal actualLineTotal) {}

    public record GuestParchiCreated(long parchiId, long id, String guestToken, String status, BigDecimal estimatedTotal,
                                     BigDecimal estimatedSubtotal, List<String> warnings,
                                     List<GuestLine> lines, OffsetDateTime createdAt) {}

    /** Read-only guest view. Never contains the token, the customer's phone, or a payment status. */
    public record GuestParchiView(long parchiId, String shopName, String shopSlug, String upiId, String customerName, String status,
                                  BigDecimal estimatedTotal, BigDecimal finalPayable,
                                  List<GuestLine> lines, OffsetDateTime createdAt) {}
}
