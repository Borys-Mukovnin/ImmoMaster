-- Removes what lease-write-commit.sql and LeaseWriteServiceCommitTests created (audit rows stay; they reference
-- revinfo only).
DELETE FROM rent_component WHERE condition_period_id IN (
  SELECT cp.id FROM condition_period cp JOIN lease l ON l.id = cp.lease_id WHERE l.lease_number LIKE 'V-2027-%');
DELETE FROM condition_period WHERE lease_id IN (SELECT id FROM lease WHERE lease_number LIKE 'V-2027-%');
DELETE FROM lease_unit WHERE lease_id IN (SELECT id FROM lease WHERE lease_number LIKE 'V-2027-%');
DELETE FROM lease_party WHERE lease_id IN (SELECT id FROM lease WHERE lease_number LIKE 'V-2027-%');
DELETE FROM lease WHERE lease_number LIKE 'V-2027-%';
DELETE FROM person WHERE id IN (8621, 8622);
DELETE FROM rental_unit WHERE id IN (8611, 8612);
DELETE FROM property WHERE id = 8601;
