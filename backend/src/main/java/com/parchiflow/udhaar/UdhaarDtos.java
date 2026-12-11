package com.parchiflow.udhaar;

import com.parchiflow.auth.AuthDtos;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public final class UdhaarDtos {
    private UdhaarDtos() {}

    public record UdhaarEntry(long id, String customerRef, String customerName, String customerPhone, Long parchiOrderId, String entryType,
                              BigDecimal amount, BigDecimal balanceAfter, LocalDate dueDate, String status, String note, OffsetDateTime createdAt) {}

    public record CustomerBalance(String customerRef, String customerName, String customerPhone, BigDecimal balance, String status,
                                  long lastEntryId, OffsetDateTime lastEntryAt, String whatsappReminderUrl) {}

    public record UdhaarLedger(List<CustomerBalance> customers, List<UdhaarEntry> entries, BigDecimal totalOutstanding) {}

    public record CreateUdhaarRequest(
            @Size(max = 32) @Pattern(regexp = "^[A-Za-z0-9_-]{3,32}$", message = "invalid customerRef") String customerRef,
            @Size(max = 80) @Pattern(regexp = AuthDtos.NO_CTRL, message = "must not contain control characters") String customerName,
            @Size(max = 20) String customerPhone,
            @Min(1) Long parchiOrderId,
            @Size(max = 6) String entryType,
            @NotNull @DecimalMin("0.01") @DecimalMax("99999999.99") @Digits(integer = 8, fraction = 2) BigDecimal amount,
            LocalDate dueDate,
            @Size(max = 255) @Pattern(regexp = AuthDtos.NO_CTRL, message = "must not contain control characters") String note,
            Boolean overrideLimit) {}

    public record SettleUdhaarRequest(
            @NotNull @DecimalMin("0.01") @DecimalMax("99999999.99") @Digits(integer = 8, fraction = 2) BigDecimal amount,
            @Size(max = 255) @Pattern(regexp = AuthDtos.NO_CTRL, message = "must not contain control characters") String note) {}
}
