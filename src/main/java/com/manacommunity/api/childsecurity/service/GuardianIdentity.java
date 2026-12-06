package com.manacommunity.api.childsecurity.service;

import com.manacommunity.api.childsecurity.entity.GuardianAuthorization;
import com.manacommunity.api.user.model.AppUser;

/** Decides whether a signed-in member is the person named on a guardian entry. */
public final class GuardianIdentity {

    private GuardianIdentity() {
    }

    public static boolean matches(GuardianAuthorization guardian, AppUser user) {
        if (guardian.getUserId() != null) {
            return guardian.getUserId().equals(user.getId());
        }
        String registered = lastTenDigits(guardian.getGuardianPhone());
        boolean samePhone = registered.length() == 10 && registered.equals(lastTenDigits(user.getPhone()));
        boolean sameEmail = guardian.getGuardianEmail() != null && !guardian.getGuardianEmail().isBlank()
                && guardian.getGuardianEmail().equalsIgnoreCase(user.getEmail());
        return samePhone || sameEmail;
    }

    public static String lastTenDigits(String phone) {
        String digits = phone == null ? "" : phone.replaceAll("[^0-9]", "");
        return digits.length() > 10 ? digits.substring(digits.length() - 10) : digits;
    }
}
