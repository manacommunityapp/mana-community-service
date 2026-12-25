package com.manacommunity.api.payments.model;

public enum PaymentReferenceType {
    MAINTENANCE_BILL, EVENT_REGISTRATION, POOJA_BOOKING,
    SPORTS_REGISTRATION, FOOD_ORDER, FOOD_GROCERY_ORDER,
    /** An order from the commerce module (vendor products); the id is a {@code CommerceOrder} id. */
    MARKETPLACE_ORDER,
    /** A neighbour-to-neighbour marketplace order; the id is a {@code MarketOrder} id. */
    MARKET_LISTING_ORDER,
    HEALTH_BOOKING, AMENITY_BOOKING, TRIP_SETTLEMENT,
    HOME_SERVICE, VENDOR_BOOKING,
    KITTY_VENDOR_BOOKING, KITTY_EXPENSE_SHARE,
    BBPS_BILL, MANUAL,
    /** A doorstep vehicle-care (Washcaro) booking; the id is a {@code VehicleCareBooking} id. */
    VEHICLE_CARE_BOOKING,
    /** A monthly vehicle-care wash plan; the id is a {@code VehicleCarePlan} id. */
    VEHICLE_CARE_PLAN,
    /** A resident adding money to their own Mana Pay wallet; the id is a {@code ManaPayTopup} id. */
    MANA_PAY_TOPUP
}
