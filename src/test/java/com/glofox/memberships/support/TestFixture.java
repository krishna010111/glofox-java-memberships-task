package com.glofox.memberships.support;

import com.glofox.memberships.config.SeedData;
import com.glofox.memberships.domain.Purchase;
import com.glofox.memberships.service.MemberLocks;
import com.glofox.memberships.service.PurchaseCommand;
import com.glofox.memberships.service.PurchaseService;
import com.glofox.memberships.storage.memory.InMemoryPlanStore;
import com.glofox.memberships.storage.memory.InMemoryPurchaseStore;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/** Wires the real service and in-memory stores without Spring, with a fixed "today". */
public class TestFixture {

	public static final LocalDate TODAY = LocalDate.of(2026, 9, 1);
	public static final Clock CLOCK = Clock.fixed(Instant.parse("2026-09-01T10:00:00Z"), ZoneOffset.UTC);

	public final InMemoryPlanStore plans = new InMemoryPlanStore();
	public final InMemoryPurchaseStore purchases = new InMemoryPurchaseStore();
	public final StubPaymentGateway gateway;
	public final PurchaseService service;

	public TestFixture() {
		this(StubPaymentGateway.alwaysSucceeds());
	}

	public TestFixture(StubPaymentGateway gateway) {
		this.gateway = gateway;
		this.service = new PurchaseService(plans, purchases, gateway, new MemberLocks(), CLOCK);
	}

	public Purchase buy(String member, UUID planId, LocalDate startDate) {
		return service.purchase(new PurchaseCommand(member, planId, startDate));
	}

	public int promoSlotsLeft() {
		return plans.findById(SeedData.LAUNCH_PROMO_PACK_ID).orElseThrow().remainingSlots();
	}

	/** All purchases (any status) stored for one member. */
	public List<Purchase> purchasesOf(String member) {
		return purchases.findByMemberKey(Purchase.memberKey(member));
	}
}