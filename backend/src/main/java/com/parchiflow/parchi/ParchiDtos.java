package com.parchiflow.parchi;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.parchiflow.auth.AuthDtos;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

public final class ParchiDtos {
    private ParchiDtos() {}

    public record ParchiSummary(long id, String customerName, String customerPhone, String origin, String status, String paymentStatus,
                                String paymentMode, BigDecimal estimatedSubtotal, BigDecimal finalPayable, int lineCount, long version,
                                OffsetDateTime createdAt, OffsetDateTime finalizedAt) {}

    public record ParchiLineDto(long id, Long rateCardItemId, String canonicalName, String rawLineText, String requestedType,
                                BigDecimal requestedQty, String requestedUnit, BigDecimal actualQty, String actualUnit,
                                BigDecimal unitRateSnapshot, String rateUnit, BigDecimal estimatedLineTotal, BigDecimal actualLineTotal,
                                String lineStatus, Long substitutedItemId, String substitutionNote) {}

    public record ParchiDetail(long id, String shopName, String customerName, String customerPhone, String origin, String status,
                               String paymentStatus, String paymentMode, String rawParchiText, BigDecimal estimatedSubtotal,
                               BigDecimal actualSubtotal, BigDecimal roundOff, BigDecimal finalPayable, long version,
                               OffsetDateTime createdAt, OffsetDateTime finalizedAt, List<ParchiLineDto> lines,
                               boolean udhaarRecorded, List<String> warnings, String shareText, String whatsappShareUrl) {}

    public record ReconcileLine(
            @NotNull @Min(1) Long lineId,
            @DecimalMin("0.000") @DecimalMax("10000") @Digits(integer = 5, fraction = 3) BigDecimal actualQty,
            @Size(max = 8) String actualUnit,
            @NotNull @Size(max = 16) String lineStatus,
            @Min(1) Long substitutedItemId,
            @Size(max = 255) @Pattern(regexp = AuthDtos.NO_CTRL, message = "must not contain control characters") String substitutionNote,
            @DecimalMin("0.01") @DecimalMax("99999.99") @Digits(integer = 5, fraction = 2) BigDecimal overrideUnitRate) {}

    /** version is mandatory (optimistic lock). finalize=true or action=FINALIZE finalizes; paymentMode CASH/UPI settles. */
    public record ReconcileRequest(
            @NotNull @Min(0) Long version,
            @com.fasterxml.jackson.annotation.JsonProperty("finalize") Boolean finalizeNow,
            @Size(max = 16) String action,
            @Size(max = 8) String paymentMode,
            @Size(max = 50) List<@Valid @NotNull ReconcileLine> lines) {}
}
