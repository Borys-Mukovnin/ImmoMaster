-- Module: admin
-- Envers revision table (F-81). Created first because every module's *_aud table references it.
-- Matches Hibernate Envers' default revision entity (sequence revinfo_seq, allocation size 50).
-- If admin later adds a custom revision entity (e.g. with the user name), extend it in a new migration.
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

CREATE SEQUENCE revinfo_seq START WITH 1 INCREMENT BY 50;

CREATE TABLE revinfo
(
  rev      INTEGER NOT NULL PRIMARY KEY,
  revtstmp BIGINT
);
