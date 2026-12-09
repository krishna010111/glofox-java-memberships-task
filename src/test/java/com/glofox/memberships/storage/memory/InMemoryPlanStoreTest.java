package com.glofox.memberships.storage.memory;

import static org.assertj.core.api.Assertions.assertThat;

import com.glofox.memberships.config.SeedData;
import com.glofox.memberships.domain.Plan;
import com.glofox.memberships.domain.PlanType;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/**
 * The atomic inventory operation on its own. The service-level race test proves the end-to-end
 * rule; this one hammers the store with enough operations that a non-atomic read-then-write
 * implementation reliably loses updates and fails.
 */
class InMemoryPlanStoreTest {

	private static final UUID PLAN_ID = UUID.randomUUID();

	private static InMemoryPlanStore storeWithSlots(int slots) {
		return new InMemoryPlanStore(List.of(new Plan(PLAN_ID, "Test", PlanType.PACK, true, 100, 1, slots)));
	}

	private static int slots(InMemoryPlanStore store) {
		return store.findById(PLAN_ID).orElseThrow().remainingSlots();
	}

	@Test
	void seedsAllPlansFromSeedData() {
		InMemoryPlanStore store = new InMemoryPlanStore();
		assertThat(store.findAll()).extracting(Plan::id)
				.containsExactlyInAnyOrderElementsOf(SeedData.PLANS.stream().map(SeedData.PlanSeed::id).toList());
		assertThat(store.findById(SeedData.LAUNCH_PROMO_PACK_ID).orElseThrow().remainingSlots()).isEqualTo(5);
	}

	@Test
	void reserveStopsAtZeroAndReleaseGivesSlotBack() {
		InMemoryPlanStore store = storeWithSlots(1);

		assertThat(store.tryReserveSlot(PLAN_ID)).isTrue();
		assertThat(store.tryReserveSlot(PLAN_ID)).isFalse();
		assertThat(slots(store)).isZero();

		store.releaseSlot(PLAN_ID);
		assertThat(slots(store)).isEqualTo(1);
	}

	@Test
	void unlimitedInventoryAlwaysReserves() {
		InMemoryPlanStore store = new InMemoryPlanStore();
		assertThat(IntStream.range(0, 100).allMatch(i -> store.tryReserveSlot(SeedData.TEN_CLASS_PACK_ID))).isTrue();
		assertThat(store.findById(SeedData.TEN_CLASS_PACK_ID).orElseThrow().remainingSlots()).isNull();
	}

	@Test
	void concurrentReservesNeitherOversellNorLoseUpdates() throws Exception {
		int threads = 16;
		int attemptsPerThread = 5_000;
		int initialSlots = 50_000; // fewer than the 80,000 attempts, so it must sell out exactly
		InMemoryPlanStore store = storeWithSlots(initialSlots);
		AtomicInteger granted = new AtomicInteger();
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(threads);
		try {
			List<Future<?>> futures = IntStream.range(0, threads).<Future<?>>mapToObj(t -> pool.submit(() -> {
				start.await();
				for (int i = 0; i < attemptsPerThread; i++) {
					if (store.tryReserveSlot(PLAN_ID)) {
						granted.incrementAndGet();
					}
				}
				return null;
			})).toList();
			start.countDown();
			for (Future<?> future : futures) {
				future.get(30, TimeUnit.SECONDS);
			}
		} finally {
			pool.shutdownNow();
		}

		assertThat(granted.get()).as("slots handed out").isEqualTo(initialSlots);
		assertThat(slots(store)).isZero();
	}
}
