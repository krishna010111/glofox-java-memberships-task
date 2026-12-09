package com.glofox.memberships.storage.memory;

import com.glofox.memberships.domain.Purchase;
import com.glofox.memberships.storage.PurchaseStore;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.stereotype.Component;

/**
 * Purchases held in a {@link ConcurrentHashMap}. Member lookups scan all purchases, which is fine
 * at this size; a database would index on the member key.
 */
@Component
public class InMemoryPurchaseStore implements PurchaseStore {

	private final ConcurrentMap<UUID, Purchase> purchases = new ConcurrentHashMap<>();

	@Override
	public void save(Purchase purchase) {
		purchases.put(purchase.id(), purchase);
	}

	@Override
	public Optional<Purchase> findById(UUID id) {
		return Optional.ofNullable(purchases.get(id));
	}

	@Override
	public List<Purchase> findByMemberKey(String memberKey) {
		return purchases.values().stream()
				.filter(purchase -> purchase.memberKey().equals(memberKey))
				.toList();
	}

	@Override
	public void delete(UUID id) {
		purchases.remove(id);
	}
}
