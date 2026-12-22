-- Clubhouse tab PINs: every account was created with the same built-in demo PIN (4829),
-- and residents had no way to change it, so anyone who knew it could charge any flat.
-- A PIN is now set by a resident of the flat; until then, counter charges go to the
-- resident's phone to approve. Clear the demo PINs and allow "no PIN yet".
ALTER TABLE IF EXISTS clubhouse.flat_tab_accounts
    ALTER COLUMN pin_hash DROP NOT NULL;

UPDATE clubhouse.flat_tab_accounts
   SET pin_hash = NULL,
       pin_failed_attempts = 0,
       pin_locked_until = NULL
 WHERE pin_hash = encode(sha256(convert_to('pin:' || society_id || ':' || flat_id || ':4829', 'UTF8')), 'hex');
