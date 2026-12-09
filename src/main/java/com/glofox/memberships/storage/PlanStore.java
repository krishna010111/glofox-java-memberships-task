package com.glofox.memberships.storage;

import com.glofox.memberships.domain.Plan;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Storage port for plans. Inventory changes are exposed as atomic operations so that a
 * database-backed implementation can map them to a single conditional UPDATE, e.g.
 * {@code UPDATE plans SET remaining_slots = remaining_slots - 1 WHERE id = ? AND remaining_slots > 0}.
 */
public interface PlanStore {

	List<Plan> findAll();

	Optional<Plan> findById(UUID id);

	/**
	 * Atomically takes one unit of inventory.
	 *
	 * @return true if a slot was taken or the plan has unlimited inventory; false if sold out
	 */
	boolean tryReserveSlot(UUID planId);

	/** Gives back one unit of inventory taken by {@link #tryReserveSlot}. No-op for unlimited inventory. */
	void releaseSlot(UUID planId);
}
