-- V015 - The date a holding's own value is from.
--
-- A typed-in fund keeps its old value when the rest of its account is saved
-- again, and the snapshot's date would then make that value look new. Null
-- when the value is from the snapshot's own date, which is the usual case.

ALTER TABLE holding ADD COLUMN IF NOT EXISTS value_as_of DATE;
