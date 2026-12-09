package com.glofox.memberships.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Locale;
import java.util.UUID;

/**
 * A membership purchase. Holds a snapshot of the plan at purchase time (name, type, price, credits)
 * so later plan edits never change what the member bought or was charged.
 *
 * @param endDate inclusive last day of an unlimited membership; null for packs (no expiry modelled)
 */
public record Purchase(
		UUID id,
		String memberName,
		UUID planId,
		String planName,
		PlanType planType,
		int amountCents,
		Integer credits,
		LocalDate startDate,
		LocalDate endDate,
		PurchaseStatus status,
		String paymentTransactionId,
		Instant createdAt) {

	/** Unlimited memberships are monthly: they cover the start date up to the day before the same date next month. */
	public static LocalDate unlimitedEndDate(LocalDate startDate) {
		return startDate.plusMonths(1).minusDays(1);
	}

	public static Purchase pending(String memberName, Plan plan, LocalDate startDate, Instant now) {
		LocalDate endDate = plan.type() == PlanType.UNLIMITED ? unlimitedEndDate(startDate) : null;
		return new Purchase(
				UUID.randomUUID(),
				memberName,
				plan.id(),
				plan.name(),
				plan.type(),
				plan.priceCents(),
				plan.credits(),
				startDate,
				endDate,
				PurchaseStatus.PENDING_PAYMENT,
				null,
				now);
	}

	public Purchase confirm(String transactionId) {
		return new Purchase(id, memberName, planId, planName, planType, amountCents, credits,
				startDate, endDate, PurchaseStatus.CONFIRMED, transactionId, createdAt);
	}

	/** Members are identified by name for this exercise; compare names ignoring case and surrounding (Unicode) spaces. */
	public static String memberKey(String memberName) {
		return memberName.strip().toLowerCase(Locale.ROOT);
	}

	public String memberKey() {
		return memberKey(memberName);
	}

	/** True if this is an unlimited membership whose period shares at least one day with [start, end]. */
	public boolean isUnlimitedOverlapping(LocalDate start, LocalDate end) {
		return planType == PlanType.UNLIMITED
				&& !startDate.isAfter(end)
				&& !start.isAfter(endDate);
	}
}