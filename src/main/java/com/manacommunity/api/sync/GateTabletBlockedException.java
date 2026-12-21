package com.manacommunity.api.sync;

import com.manacommunity.api.exception.ManaCommunityException;
import org.springframework.http.HttpStatus;

/** An admin has blocked this tablet, for example because it was lost. The app wipes its saved passes on this status. */
public class GateTabletBlockedException extends ManaCommunityException {

    public GateTabletBlockedException() {
        super("This tablet has been blocked. Ask your admin to unblock it.", HttpStatus.LOCKED, "GATE_TABLET_BLOCKED");
    }
}
