package de.immomaster.admin.internal.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Initial administrator, created on startup when no ADMIN account exists yet. Set via environment
 * variables {@code IMMOMASTER_ADMIN_INITIAL_USER_LOGIN} / {@code ..._PASSWORD}; never commit a
 * password (AGENTS.md rule 11).
 */
@ConfigurationProperties("immomaster.admin.initial-user")
record InitialAdminProperties(String login, String password) {}
