package com.glofox.memberships.service;

import static com.glofox.memberships.config.SeedData.LAUNCH_PROMO_PACK_ID;
import static com.glofox.memberships.config.SeedData.MONTHLY_UNLIMITED_ID;
import static com.glofox.memberships.support.TestFixture.TODAY;
import static org.assertj.core.api.Assertions.assertThat;

import com.glofox.memberships.domain.ErrorCode;
import com.glofox.memberships.domain.MembershipException;
import com.glofox.memberships.domain.Purchase;
import com.glofox.memberships.domain.PurchaseStatus;
import com.glofox.memberships.support.StubPaymentGateway;
import com.glofox.memberships.support.TestFixture;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.RepeatedTest;

/**
 * Races many purchases against each other. All threads wait on a latch and start together to
 * maximise contention; the gateway sleeps to widen the window between reserve and confirm.
 * Repeated because a race that passes once can still be wrong.
 */
class PurchaseConcurrencyTest {

	private static final int THREADS = 40;

	/** Runs {@code attempt(i)} for i in [0, THREADS) concurrently; returns outcome counts by code (or "OK"). */
	private static Map<String, Integer> race(IntFunctionWithResult attempt) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(THREADS);
		CountDownLatch start = new CountDownLatch(1);
		Map<String, Integer> outcomes = new ConcurrentHashMap<>();
		try {
			List<Future<?>> futures = new ArrayList<>();
			for (int i = 0; i < THREADS; i++) {
				int n = i;
				futures.add(pool.submit((Callable<Void>) () -> {
					start.await();
					String outcome;
					try {
						attempt.apply(n);
						outcome = "OK";
					} catch (MembershipException e) {
						outcome = e.code().name();
					}
					outcomes.merge(outcome, 1, Integer::sum);
					return null;
				}));
			}
			start.countDown();
			for (Future<?> future : futures) {
				future.get(30, TimeUnit.SECONDS);
			}
		} finally {
			pool.shutdownNow();
		}
		return outcomes;
	}

	@FunctionalInterface
	private interface IntFunctionWithResult {
		Purchase apply(int i);
	}

	@RepeatedTest(5)
	void neverSellsMorePromoSlotsThanAvailable() throws Exception {
		TestFixture f = new TestFixture(StubPaymentGateway.alwaysSucceeds().withLatency(5));

		Map<String, Integer> outcomes = race(i -> f.buy("Member " + i, LAUNCH_PROMO_PACK_ID, TODAY));

		assertThat(outcomes).containsEntry("OK", 5).containsEntry(ErrorCode.PLAN_SOLD_OUT.name(), THREADS - 5);
		assertThat(f.promoSlotsLeft()).isZero();
		assertThat(f.gateway.calls()).as("only buyers who got a slot are charged").isEqualTo(5);
	}

	@RepeatedTest(5)
	void sameMemberRacingForUnlimitedGetsExactlyOne() throws Exception {
		TestFixture f = new TestFixture(StubPaymentGateway.alwaysSucceeds().withLatency(5));

		Map<String, Integer> outcomes = race(i -> f.buy(i % 2 == 0 ? "Alice" : "alice ", MONTHLY_UNLIMITED_ID, TODAY));

		assertThat(outcomes).containsEntry("OK", 1)
				.containsEntry(ErrorCode.UNLIMITED_MEMBERSHIP_ALREADY_ACTIVE.name(), THREADS - 1);
		assertThat(f.purchasesOf("Alice")).hasSize(1);
	}

	@RepeatedTest(5)
	void paymentFailuresDuringARaceReturnTheirSlots() throws Exception {
		// Every other charge is declined. Declined buyers must hand their slot back, so inventory
		// is conserved: confirmed purchases + remaining slots == 5, and nothing is left pending.
		TestFixture f = new TestFixture(
				StubPaymentGateway.alwaysSucceeds().withLatency(5).declineWhen(call -> call % 2 == 0));
		Map<String, Integer> outcomes = race(i -> f.buy("Member " + i, LAUNCH_PROMO_PACK_ID, TODAY));

		List<Purchase> stored = IntStream.range(0, THREADS)
				.mapToObj(i -> f.purchasesOf("Member " + i))
				.flatMap(List::stream)
				.toList();
		assertThat(stored).allMatch(p -> p.status() == PurchaseStatus.CONFIRMED);
		assertThat(stored).hasSize(outcomes.getOrDefault("OK", 0));
		assertThat(stored.size() + f.promoSlotsLeft()).isEqualTo(5);
		assertThat(outcomes).containsKey(ErrorCode.PAYMENT_DECLINED.name());
	}
}
