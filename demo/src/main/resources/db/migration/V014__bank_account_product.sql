-- V014 - The bank's product name for a linked account.
--
-- Some banks (DNB) put the holder's name in an account's name, so every
-- account reads the same. The product, such as Brukskonto, tells them apart.
-- Null for accounts linked before this column, and when the bank gives none.

ALTER TABLE bank_link_account ADD COLUMN IF NOT EXISTS product TEXT;
