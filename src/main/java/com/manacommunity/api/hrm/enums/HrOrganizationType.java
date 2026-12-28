package com.manacommunity.api.hrm.enums;

public enum HrOrganizationType {
    RESTAURANT,
    GROCERY,
    SUPERMARKET,
    SALON,
    SPORTS_ACADEMY,
    APARTMENT_ASSOCIATION,
    RWA,
    HOME_SERVICES,
    CLINIC,
    RETAIL_STORE,
    LOGISTICS,
    OTHER;

    public boolean isSocietyAssociation() {
        return this == APARTMENT_ASSOCIATION || this == RWA;
    }
}
