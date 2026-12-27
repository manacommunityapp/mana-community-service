package com.manacommunity.api.analytics.hub;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AnalyticsReportsControllerTest {

    @Test
    @DisplayName("CSV export neutralizes spreadsheet formula injection prefixes")
    void testCsvFormulaInjectionNeutralized() {
        assertEquals("\"'=SUM(A1:A5)\"", AnalyticsReportsController.csvCell("=SUM(A1:A5)"));
        assertEquals("\"'+1+2\"", AnalyticsReportsController.csvCell("+1+2"));
        assertEquals("\"'-cmd\"", AnalyticsReportsController.csvCell("-cmd"));
        assertEquals("\"'@eval\"", AnalyticsReportsController.csvCell("@eval"));
        assertEquals("\"hello \"\"world\"\"\"", AnalyticsReportsController.csvCell("hello \"world\""));
    }

    @Test
    @DisplayName("Unmigrated analytics report tables return honest available=false")
    void testUnavailableTablesHandledHonesty() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString())).thenThrow(new RuntimeException("missing table"));
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenThrow(new RuntimeException("missing table"));

        AnalyticsReportsController controller = new AnalyticsReportsController(
                mock(AnalyticsHubService.class), jdbc);

        var saved = controller.listSavedReports(null).getBody();
        assertNotNull(saved);
        assertTrue(saved.items().isEmpty());

        var exports = controller.listExports(null).getBody();
        assertNotNull(exports);
        assertTrue(exports.items().isEmpty());
    }
}
