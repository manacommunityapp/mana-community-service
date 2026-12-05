package com.manacommunity.api.childsecurity.service;

/** Raised after an escalation attempt is recorded; delivery happens once that record is committed. */
public record GuardianAlertRequested(Long escalationLogId) {
}
