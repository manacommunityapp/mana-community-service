package com.manacommunity.api.slice.controller;

import com.manacommunity.api.controller.FeedTickerController;
import com.manacommunity.api.dto.FeedTickerResponse;
import com.manacommunity.api.service.FeedTickerService;
import com.manacommunity.api.support.BaseWebMvcTest;
import com.manacommunity.api.support.TestDataBuilder;
import com.manacommunity.api.support.WithMockUserPrincipal;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(FeedTickerController.class)
@AutoConfigureMockMvc(addFilters = false)
@DisplayName("FeedTickerController")
class FeedTickerControllerTest extends BaseWebMvcTest {

    @MockitoBean LoggedInUserService loggedInUserService;
    @MockitoBean FeedTickerService feedTickerService;

    @Test
    @WithMockUserPrincipal(role = "MEMBER")
    @DisplayName("GET /api/posts/ticker returns lightweight ticker payload")
    void getTicker_returns200() throws Exception {
        AppUser user = TestDataBuilder.memberUser();
        when(loggedInUserService.resolve(any())).thenReturn(user);
        when(feedTickerService.getTicker(eq(user), eq(true), eq(false), eq(true)))
                .thenReturn(new FeedTickerResponse(
                        List.of(new FeedTickerResponse.EventTickerItem(
                                10L, "Gala", "PARTY", null, "PUBLISHED",
                                "2026-12-20", null, null, null, "Clubhouse", null, "FREE"
                        )),
                        List.of(),
                        List.of()
                ));

        mockMvc.perform(get("/api/posts/ticker")
                        .param("includeEvents", "true")
                        .param("includeSports", "false")
                        .param("includeNotices", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.events[0].id").value(10L))
                .andExpect(jsonPath("$.events[0].title").value("Gala"))
                .andExpect(jsonPath("$.tournaments").isEmpty());
    }
}
