package com.manacommunity.api.sync;

import com.manacommunity.api.exception.ManaCommunityException;
import org.springframework.http.HttpStatus;

/** A new tablet that an admin has not approved yet. It gets no key and no saved passes until then. */
public class GateTabletPendingException extends ManaCommunityException {

    public GateTabletPendingException(String deviceId) {
        super("This tablet is waiting for an admin to approve it in Security > Gate tablets (tablet " + deviceId + ").",
                HttpStatus.LOCKED, "GATE_TABLET_PENDING");
    }
}
