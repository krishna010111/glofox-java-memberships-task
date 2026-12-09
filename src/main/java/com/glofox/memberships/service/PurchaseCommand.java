package com.glofox.memberships.service;

import java.time.LocalDate;
import java.util.UUID;

/** A purchase request that has passed shape validation (non-blank name, parseable id and date). */
public record PurchaseCommand(String memberName, UUID planId, LocalDate startDate) {
}
