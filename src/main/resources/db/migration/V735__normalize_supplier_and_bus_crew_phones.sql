-- Suppliers and school-bus crews are recognised by the mobile number they sign in with. Lookups
-- match on the digits, so keep these numbers as digits only (spaces, dashes and "+" removed).
UPDATE supplier_profiles SET mobile = regexp_replace(mobile, '\D', '', 'g')
 WHERE mobile IS NOT NULL AND mobile ~ '\D';
UPDATE school_bus SET driver_phone = regexp_replace(driver_phone, '\D', '', 'g')
 WHERE driver_phone IS NOT NULL AND driver_phone ~ '\D';
UPDATE school_bus SET attendant_phone = regexp_replace(attendant_phone, '\D', '', 'g')
 WHERE attendant_phone IS NOT NULL AND attendant_phone ~ '\D';
