package com.glofox.memberships.storage;

import com.glofox.memberships.domain.Purchase;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Storage port for purchases. Deliberately free of business rules. */
public interface PurchaseStore {

	/** Inserts or replaces the purchase with the same id. */
	void save(Purchase purchase);

	Optional<Purchase> findById(UUID id);

	/** All purchases (any status) for a member, matched by {@link Purchase#memberKey(String)}. */
	List<Purchase> findByMemberKey(String memberKey);

	void delete(UUID id);
}
