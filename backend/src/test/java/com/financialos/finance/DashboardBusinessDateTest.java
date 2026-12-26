package com.financialos.finance;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class DashboardBusinessDateTest {
    @Test
    void usesSaoPauloDateWhenUtcHasAlreadyAdvancedToTheNextDay() {
        Instant nearMidnightInSaoPaulo = Instant.parse("2026-12-26T02:30:00Z");

        assertEquals(LocalDate.of(2026, 12, 25), DashboardService.businessDate(nearMidnightInSaoPaulo));
    }
}
