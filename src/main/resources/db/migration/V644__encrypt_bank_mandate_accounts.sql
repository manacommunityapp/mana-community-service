-- Field-level encrypted account numbers require room for AES-GCM ciphertext.
-- Legacy plaintext values remain readable by EncryptedStringConverter and are
-- encrypted when the corresponding mandate is next written.
ALTER TABLE bank_mandates
    ALTER COLUMN account_number TYPE VARCHAR(512);
