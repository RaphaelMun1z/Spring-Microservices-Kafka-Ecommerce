package io.github.ecommerce.order_service.dtos.res;

import io.github.ecommerce.order_service.entities.RevenueEntry.Activity;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record MeiRevenueReport(int year, LocalDate openedOn, BigDecimal referenceLimit,
                               boolean expansionConditional, BigDecimal recognizedRevenue,
                               BigDecimal reversals, BigDecimal recordedNetRevenue, BigDecimal remainingToReference,
                               BigDecimal percentageOfReference, boolean referenceExceeded, List<Month> months) {
    public record Bucket(Activity activity, boolean fiscalDocument, BigDecimal recognizedRevenue,
                         BigDecimal reversals) {}

    public record Month(int month, BigDecimal recognizedRevenue, BigDecimal reversals,
                        BigDecimal recordedNetRevenue, List<Bucket> buckets) {}
}
