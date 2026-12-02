-- Removes the data of monthly-charges.sql and the charges generated for it.
DELETE FROM charge WHERE lease_id BETWEEN 9921 AND 9925;
DELETE FROM charge_aud WHERE lease_id BETWEEN 9921 AND 9925;
DELETE FROM rent_component WHERE condition_period_id BETWEEN 9931 AND 9936;
DELETE FROM condition_period WHERE id BETWEEN 9931 AND 9936;
DELETE FROM lease_unit WHERE id BETWEEN 9941 AND 9947;
DELETE FROM lease WHERE id BETWEEN 9921 AND 9925;
DELETE FROM rental_unit WHERE id BETWEEN 9911 AND 9917;
DELETE FROM property WHERE id = 9901;
