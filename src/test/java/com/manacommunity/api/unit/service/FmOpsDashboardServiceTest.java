package com.manacommunity.api.unit.service;

import com.manacommunity.api.fm.ops.FmOpsDashboardService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("FmOpsDashboardService")
class FmOpsDashboardServiceTest {

    @Test
    @DisplayName("refreshAllCommunitySnapshots queries the real community table/columns (id, active), not communities/community_id")
    void refreshQueriesCommunityTableByIdAndActive() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(eq("SELECT id FROM community WHERE active = true LIMIT 100"), eq(Long.class)))
                .thenReturn(List.of());

        FmOpsDashboardService service = new FmOpsDashboardService(jdbc);
        service.refreshAllCommunitySnapshots();

        verify(jdbc).queryForList("SELECT id FROM community WHERE active = true LIMIT 100", Long.class);
    }
}
