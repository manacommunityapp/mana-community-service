package com.manacommunity.api.cache;

public final class CacheKeyConstants {

    private CacheKeyConstants() {}

    public static final String COMMUNITY_CONFIG     = "community-config";
    public static final String USER_PERMISSIONS     = "user-permissions";
    public static final String COMMUNITY_RESIDENTS  = "community-residents";
    public static final String COMMUNITY_PREAPPROVED= "community-preapproved";
    public static final String STAFF_ON_DUTY        = "staff-on-duty";
    public static final String AMENITY_SLOTS        = "amenity-slots";
    public static final String VENDOR_CATALOG       = "vendor-catalog";
    public static final String SKU_STOCK            = "sku-stock";
    public static final String DASHBOARD            = "dashboard";

    public static String communityConfig(Long communityId) {
        return "community:" + communityId + ":config";
    }

    public static String userPermissions(Long userId) {
        return "user:" + userId + ":permissions";
    }

    public static String communityResidents(Long communityId) {
        return "community:" + communityId + ":residents";
    }

    public static String communityPreApproved(Long communityId) {
        return "community:" + communityId + ":preapproved";
    }

    public static String staffOnDuty(Long communityId) {
        return "community:" + communityId + ":staff:onduty";
    }

    public static String amenitySlots(Long amenityId, String date) {
        return "amenity:" + amenityId + ":slots:" + date;
    }

    public static String vendorCatalog(Long vendorId) {
        return "vendor:" + vendorId + ":catalog";
    }

    public static String skuStock(Long skuId, Long locationId) {
        return "sku:" + skuId + ":stock:" + locationId;
    }

    public static String dashboard(Long communityId, String type) {
        return "dashboard:" + communityId + ":" + type;
    }
}
