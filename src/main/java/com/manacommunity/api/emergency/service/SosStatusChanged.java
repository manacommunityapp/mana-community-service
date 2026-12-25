package com.manacommunity.api.emergency.service;

import com.manacommunity.api.emergency.entity.SosIncident;

/** Tells the module that raised an SOS (named by its reference) how staff are responding to it. */
public record SosStatusChanged(String reference, SosIncident.IncidentStatus status) {
}
