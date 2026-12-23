package io.github.ecommerce.order_service.services;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class RevenueLimitTests {
    @Test
    void countsOpeningMonthAndAppliesYearSpecificReferenceAmounts() {
        assertEquals(new BigDecimal("6750.00"), RevenueService.meiReferenceLimit(2026, LocalDate.of(2026, 12, 31)));
        assertEquals(new BigDecimal("9166.67"), RevenueService.meiReferenceLimit(2027, LocalDate.of(2027, 12, 31)));
        assertEquals(new BigDecimal("23333.34"), RevenueService.meiReferenceLimit(2028, LocalDate.of(2028, 11, 30)));
        assertEquals(new BigDecimal("140000.00"), RevenueService.meiReferenceLimit(2029, LocalDate.of(2028, 11, 30)));
    }
}
