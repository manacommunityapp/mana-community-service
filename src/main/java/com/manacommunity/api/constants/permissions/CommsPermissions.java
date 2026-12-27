package com.manacommunity.api.constants.permissions;

import java.util.List;

/**
 * Granular Communication Center permissions separating read-only template viewing
 * from editing and sending test or bulk communications.
 */
public final class CommsPermissions {

    private CommsPermissions() {}

    public static final String VIEW_COMMS_TEMPLATES = "VIEW_COMMS_TEMPLATES";
    public static final String EDIT_COMMS_TEMPLATES = "EDIT_COMMS_TEMPLATES";
    public static final String SEND_TEST_COMMS      = "SEND_TEST_COMMS";
    public static final String VIEW_COMMS_DELIVERY  = "VIEW_COMMS_DELIVERY";

    public static final List<String> ALL = List.of(
            VIEW_COMMS_TEMPLATES,
            EDIT_COMMS_TEMPLATES,
            SEND_TEST_COMMS,
            VIEW_COMMS_DELIVERY
    );
}
