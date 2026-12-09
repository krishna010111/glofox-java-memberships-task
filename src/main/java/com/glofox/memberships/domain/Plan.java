package com.glofox.memberships.domain;

import java.util.UUID;

/**
 * A membership plan a studio sells. Immutable: inventory changes produce a new instance.
 *
 * @param credits        class credits for pack plans; null for unlimited plans
 * @param remainingSlots finite inventory; null means unlimited inventory
 */
public record Plan(
		UUID id,
		String name,
		PlanType type,
		boolean active,
		int priceCents,
		Integer credits,
		Integer remainingSlots) {

	public boolean hasLimitedInventory() {
		return remainingSlots != null;
	}

	public Plan withRemainingSlots(int slots) {
		return new Plan(id, name, type, active, priceCents, credits, slots);
	}
}
