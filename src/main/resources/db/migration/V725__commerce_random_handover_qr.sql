-- An order's handover QR code was 'QR-MANA-' followed by the order number,
-- which the seller already knows, so a seller could complete an order without
-- the buyer. New orders get a random code; this gives existing orders one too.
-- gen_random_uuid() is built into Postgres 13 and later.

UPDATE manacommunity.commerce_order
   SET qr_token = 'QR-' || upper(replace(gen_random_uuid()::text, '-', ''))
 WHERE qr_token LIKE 'QR-MANA-%';

UPDATE manacommunity.commerce_handover_pass p
   SET qr_payload = o.qr_token
  FROM manacommunity.commerce_order o
 WHERE p.order_id = o.id
   AND p.qr_payload LIKE 'QR-MANA-%';
