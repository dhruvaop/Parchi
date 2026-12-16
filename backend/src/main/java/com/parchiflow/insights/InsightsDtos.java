package com.parchiflow.insights;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public final class InsightsDtos {
    private InsightsDtos() {}

    public record DaySummary(LocalDate date, int parchiCount, BigDecimal estimatedTotal, BigDecimal finalisedTotal, BigDecimal variance) {}

    public record RateChange(String itemName, BigDecimal oldRate, BigDecimal newRate, OffsetDateTime changedAt) {}

    /** Daily parchi and sales summary. Variance is finalised payable minus the estimate, for FINALIZED slips only. */
    public record InsightsResponse(
            int windowDays,
            int parchiCount,
            int pendingWeighIn,
            int customerSubmissions,
            BigDecimal estimatedTotal,
            BigDecimal finalisedTotal,
            BigDecimal varianceTotal,
            List<DaySummary> days,
            List<RateChange> recentRateChanges) {}
}
