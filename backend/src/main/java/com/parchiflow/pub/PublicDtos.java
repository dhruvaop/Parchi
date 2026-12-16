package com.parchiflow.pub;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.parchiflow.auth.AuthDtos;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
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

    /** `rateCardItemId` is the stored name. The spec body sends `itemId`. Qty may be `requestedAmount` for AMOUNT_INR. */
    public record GuestLineRequest(
            @JsonAlias("itemId") @jakarta.validation.constraints.Min(1) Long rateCardItemId,
            @Size(max = 120) @Pattern(regexp = AuthDtos.NO_CTRL, message = "must not contain control characters") String rawLineText,
            @NotBlank @Size(max = 12) String requestedType,
            @DecimalMin("0.001") @DecimalMax("10000") @Digits(integer = 5, fraction = 3) BigDecimal requestedQty,
            @DecimalMin("0.01") @DecimalMax("100000") @Digits(integer = 6, fraction = 2) BigDecimal requestedAmount,
            @Size(max = 8) String requestedUnit) {
        public BigDecimal quantity() {
            return requestedQty != null ? requestedQty : requestedAmount;
        }
    }

    /** `lines` is the existing body. `items` is the spec body. When both are sent, `lines` is used. */
    public record CreateGuestParchiRequest(
            @NotBlank @Size(max = 80) @Pattern(regexp = AuthDtos.NO_CTRL, message = "must not contain control characters") String customerName,
            @Size(max = 20) String customerPhone,
            @Size(max = 2000) String rawParchiText,
            @Valid @Size(max = 50, message = "at most 50 lines per parchi") List<@Valid @NotNull GuestLineRequest> lines,
            @Valid @Size(max = 50, message = "at most 50 lines per parchi") List<@Valid @NotNull GuestLineRequest> items) {
        public List<GuestLineRequest> submittedLines() {
            if (lines != null && !lines.isEmpty()) return lines;
            return items == null ? List.of() : items;
        }
    }

    public record GuestLine(long id, Long rateCardItemId, String canonicalName, String rawLineText, String requestedType,
                            BigDecimal requestedQty, String requestedUnit, BigDecimal unitRateSnapshot,
                            BigDecimal estimatedLineTotal, String lineStatus, BigDecimal actualQty, BigDecimal actualLineTotal) {}

    public record GuestParchiCreated(long parchiId, long id, String guestToken, String status, BigDecimal estimatedTotal,
                                     BigDecimal estimatedSubtotal, List<String> warnings,
                                     List<GuestLine> lines, OffsetDateTime createdAt, String parchiRef) {}

    /** Read-only guest view. Never contains the token, the customer's phone, or a payment status. */
    public record GuestParchiView(long parchiId, String shopName, String shopSlug, String upiId, String customerName, String status,
                                  BigDecimal estimatedTotal, BigDecimal finalPayable,
                                  List<GuestLine> lines, OffsetDateTime createdAt, String parchiRef) {}
}
