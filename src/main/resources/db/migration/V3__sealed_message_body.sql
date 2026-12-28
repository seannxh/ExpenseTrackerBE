-- Message text is now stored encrypted (AES-256-GCM, see MessageCipher) in this new column. The old `body` column stays
-- for messages sent before encryption, which are still shown as they are until they are re-encrypted.
ALTER TABLE direct_messages ADD COLUMN sealed_body TEXT;
