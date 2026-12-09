package com.glofox.memberships.storage.memory;

import com.glofox.memberships.config.SeedData;
import com.glofox.memberships.domain.Plan;
import com.glofox.memberships.domain.PlanType;
import com.glofox.memberships.storage.PlanStore;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.stereotype.Component;

/**
 * Plans held in a {@link ConcurrentHashMap}. Inventory updates go through {@code compute*}, which
 * runs the update function atomically for that key: two threads can never both read
 * {@code remainingSlots == 1} and both decrement it.
 */
@Component
public class InMemoryPlanStore implements PlanStore {

	private final ConcurrentMap<UUID, Plan> plans = new ConcurrentHashMap<>();

	public InMemoryPlanStore() {
		this(SeedData.PLANS.stream().map(InMemoryPlanStore::fromSeed).toList());
	}

	public InMemoryPlanStore(List<Plan> initialPlans) {
		initialPlans.forEach(plan -> plans.put(plan.id(), plan));
	}

	private static Plan fromSeed(SeedData.PlanSeed seed) {
		return new Plan(seed.id(), seed.name(), PlanType.fromWireValue(seed.type()), seed.active(),
				seed.priceCents(), seed.credits(), seed.remainingSlots());
	}

	@Override
	public List<Plan> findAll() {
		return plans.values().stream().sorted(Comparator.comparing(Plan::id)).toList();
	}

	@Override
	public Optional<Plan> findById(UUID id) {
		return Optional.ofNullable(plans.get(id));
	}

	@Override
	public boolean tryReserveSlot(UUID planId) {
		AtomicBoolean reserved = new AtomicBoolean(false);
		plans.computeIfPresent(planId, (id, plan) -> {
			if (!plan.hasLimitedInventory()) {
				reserved.set(true);
				return plan;
			}
			if (plan.remainingSlots() > 0) {
				reserved.set(true);
				return plan.withRemainingSlots(plan.remainingSlots() - 1);
			}
			return plan;
		});
		return reserved.get();
	}

	@Override
	public void releaseSlot(UUID planId) {
		plans.computeIfPresent(planId, (id, plan) -> plan.hasLimitedInventory()
				? plan.withRemainingSlots(plan.remainingSlots() + 1)
				: plan);
	}
}
