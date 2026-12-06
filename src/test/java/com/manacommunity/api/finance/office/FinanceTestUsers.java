package com.manacommunity.api.finance.office;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Users for the finance office tests: an id, a role and a society. */
final class FinanceTestUsers {

    private FinanceTestUsers() {
    }

    static AppUser user(long id, String role, long communityId) {
        AppUser user = mock(AppUser.class);
        Community community = mock(Community.class);
        when(community.getId()).thenReturn(communityId);
        when(user.getId()).thenReturn(id);
        when(user.getCommunity()).thenReturn(community);
        when(user.getFullName()).thenReturn(role.toLowerCase() + id);
        when(user.getFlatNo()).thenReturn("A-" + id);
        when(user.hasRole(role)).thenReturn(true);
        return user;
    }

    static com.manacommunity.api.model.Invoice invoice(long id, AppUser resident, long communityId, String total, String status,
                                                       java.time.LocalDate due) {
        Community community = mock(Community.class);
        when(community.getId()).thenReturn(communityId);
        return com.manacommunity.api.model.Invoice.builder().id(id).invoiceNumber("INV-" + id).resident(resident)
                .community(community).taxableAmount(new java.math.BigDecimal(total)).cgst(java.math.BigDecimal.ZERO)
                .sgst(java.math.BigDecimal.ZERO).totalAmount(new java.math.BigDecimal(total)).status(status).dueDate(due).build();
    }
}
