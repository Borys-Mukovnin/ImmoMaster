-- #29: remark of a lease ("Bemerkung" in the create-lease wizard, figure 9), e.g. the handover date.
-- Free text that may name persons, so the anonymization of former tenants (F-82) must clear it.
ALTER TABLE lease ADD COLUMN remark VARCHAR(1000);
ALTER TABLE lease_aud ADD COLUMN remark VARCHAR(1000);
