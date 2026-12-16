package com.parchiflow.ratecard;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.parchiflow.auth.AuthDtos;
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

public final class RateCardDtos {
    private RateCardDtos() {}

    /** Used for both POST and PUT. `active` is only honoured on PUT. Strict allowlist: unknown fields => 400. */
    public record RateCardItemRequest(
            @NotBlank @Size(max = 80) @Pattern(regexp = AuthDtos.NO_CTRL, message = "must not contain control characters") String canonicalName,
            @Size(max = 20) List<@NotBlank @Size(max = 40) @Pattern(regexp = AuthDtos.NO_CTRL, message = "must not contain control characters") String> aliases,
            @NotBlank @Size(max = 4) String baseUnit,
            @NotNull @DecimalMin("0.01") @DecimalMax("99999.99") @Digits(integer = 5, fraction = 2) BigDecimal ratePerBaseUnit,
            @JsonProperty("isLoose") Boolean isLoose,
            Boolean inStock,
            Boolean active,
            @Size(max = 255) @Pattern(regexp = AuthDtos.NO_CTRL, message = "must not contain control characters") String reason) {}

    public record RateCardItemDto(
            long id,
            String canonicalName,
            List<String> aliases,
            String baseUnit,
            BigDecimal ratePerBaseUnit,
            @JsonProperty("isLoose") boolean isLoose,
            boolean inStock,
            boolean active,
            OffsetDateTime updatedAt) {}

    public record RateHistoryEntry(BigDecimal oldRate, BigDecimal newRate, OffsetDateTime changedAt, String reason) {}

    /** Spec rate update: only the new rate and an optional reason. Other fields stay as they are. */
    public record RatePatchRequest(
            @NotNull @DecimalMin("0.01") @DecimalMax("99999.99") @Digits(integer = 5, fraction = 2) BigDecimal ratePerBaseUnit,
            @Size(max = 255) @Pattern(regexp = AuthDtos.NO_CTRL, message = "must not contain control characters") String reason) {}
}
