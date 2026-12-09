package com.glofox.memberships.api;

import com.glofox.memberships.domain.Plan;
import java.util.UUID;

/** Null credits / remaining_slots mean "not applicable / unlimited". */
public record PlanResponse(
		UUID id,
		String name,
		String type,
		boolean active,
		int priceCents,
		Integer credits,
		Integer remainingSlots) {

	static PlanResponse from(Plan plan) {
		return new PlanResponse(plan.id(), plan.name(), plan.type().wireValue(), plan.active(),
				plan.priceCents(), plan.credits(), plan.remainingSlots());
	}
}
