package com.parchiflow.parser;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;

public final class ParseDtos {
    private ParseDtos() {}

    public record ParseParchiRequest(@NotBlank @Size(max = 2000) String rawText) {}

    public record ParsedLine(int lineIndex, String rawLineText, String normalizedText, String itemKey, boolean matched,
                             Long rateCardItemId, String canonicalName, String requestedType, BigDecimal requestedQty,
                             String requestedUnit, BigDecimal budgetRupees, BigDecimal unitRateSnapshot,
                             BigDecimal estimatedLineTotal, String lineStatus, String confidence, String reason, List<String> warnings) {}

    public record ParseParchiResponse(List<ParsedLine> parsedLines, BigDecimal estimatedSubtotal, int unmatchedCount,
                                      List<String> ignoredLines) {}
}
