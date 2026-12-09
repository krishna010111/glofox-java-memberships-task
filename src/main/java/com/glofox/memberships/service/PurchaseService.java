package com.glofox.memberships.service;

import com.glofox.memberships.domain.ErrorCode;
import com.glofox.memberships.domain.MembershipException;
import com.glofox.memberships.domain.Plan;
import com.glofox.memberships.domain.PlanType;
import com.glofox.memberships.domain.Purchase;
import com.glofox.memberships.payment.PaymentGateway;
import com.glofox.memberships.payment.PaymentGateway.PaymentFailedException;
import com.glofox.memberships.storage.PlanStore;
import com.glofox.memberships.storage.PurchaseStore;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Owns the purchase business rules.
 *
 * <p>A purchase runs in three steps:
 * <ol>
 *   <li><b>Reserve</b> (short critical section, per member): check the unlimited rule, take a promo
 *       slot atomically, and record the purchase as {@code PENDING_PAYMENT}. The pending record is
 *       what stops a concurrent request for the same member from also passing the unlimited check.</li>
 *   <li><b>Charge</b> the payment gateway, outside any lock, so a slow gateway never blocks other
 *       members or holds inventory locks.</li>
 *   <li><b>Confirm</b> on success, or <b>compensate</b> on failure: delete the pending record and
 *       return the slot, so no purchase remains and inventory ends where it started.</li>
 * </ol>
 */
@Service
public class PurchaseService {

	private static final Logger log = LoggerFactory.getLogger(PurchaseService.class);

	/** How far ahead a membership may start. Also keeps date arithmetic far from LocalDate's limits. */
	static final int MAX_START_DAYS_AHEAD = 365;

	private final PlanStore plans;
	private final PurchaseStore purchases;
	private final PaymentGateway paymentGateway;
	private final MemberLocks memberLocks;
	private final Clock clock;

	public PurchaseService(PlanStore plans, PurchaseStore purchases, PaymentGateway paymentGateway,
						   MemberLocks memberLocks, Clock clock) {
		this.plans = plans;
		this.purchases = purchases;
		this.paymentGateway = paymentGateway;
		this.memberLocks = memberLocks;
		this.clock = clock;
	}

	public List<Plan> listPlans() {
		return plans.findAll();
	}

	public Purchase getPurchase(UUID id) {
		return purchases.findById(id).orElseThrow(() -> new MembershipException(
				ErrorCode.PURCHASE_NOT_FOUND, "Purchase " + id + " not found"));
	}

	public Purchase purchase(PurchaseCommand command) {
		Plan plan = plans.findById(command.planId()).orElseThrow(() -> new MembershipException(
				ErrorCode.PLAN_NOT_FOUND, "Plan " + command.planId() + " does not exist"));
		if (!plan.active()) {
			throw new MembershipException(ErrorCode.PLAN_INACTIVE, "Plan " + plan.id() + " is not available for purchase");
		}
		LocalDate today = LocalDate.now(clock);
		if (command.startDate().isBefore(today)) {
			throw new MembershipException(ErrorCode.START_DATE_IN_PAST, "start_date must be today or later");
		}
		if (command.startDate().isAfter(today.plusDays(MAX_START_DAYS_AHEAD))) {
			throw new MembershipException(ErrorCode.START_DATE_TOO_FAR,
					"start_date must be at most " + MAX_START_DAYS_AHEAD + " days from today");
		}

		Purchase pending = reserve(command, plan);
		PaymentGateway.PaymentResult result;
		try {
			result = paymentGateway.charge(pending.amountCents(), pending.memberName());
		} catch (PaymentFailedException e) {
			compensate(pending);
			throw new MembershipException(ErrorCode.PAYMENT_DECLINED, "Payment was declined: " + e.getMessage(), e);
		} catch (RuntimeException e) {
			// Unexpected gateway error. We assume no charge happened; see SUBMISSION.md for the caveat.
			log.error("Payment gateway error for purchase {}", pending.id(), e);
			compensate(pending);
			throw new MembershipException(ErrorCode.PAYMENT_GATEWAY_ERROR, "Payment could not be processed", e);
		}

		// The member has been charged from here on, so never compensate: if saving fails, the pending
		// purchase keeps its slot and can be reconciled against the transaction id.
		Purchase confirmed = pending.confirm(result.transactionId());
		purchases.save(confirmed);
		return confirmed;
	}

	private Purchase reserve(PurchaseCommand command, Plan plan) {
		String memberKey = Purchase.memberKey(command.memberName());
		ReentrantLock lock = memberLocks.lockFor(memberKey);
		lock.lock();
		try {
			if (plan.type() == PlanType.UNLIMITED) {
				ensureNoOverlappingUnlimited(memberKey, command.startDate());
			}
			if (!plans.tryReserveSlot(plan.id())) {
				throw new MembershipException(ErrorCode.PLAN_SOLD_OUT, "Plan " + plan.id() + " is sold out");
			}
			Purchase pending = Purchase.pending(command.memberName(), plan, command.startDate(), clock.instant());
			try {
				purchases.save(pending);
			} catch (RuntimeException e) {
				plans.releaseSlot(plan.id());
				throw e;
			}
			return pending;
		} finally {
			lock.unlock();
		}
	}

	private void ensureNoOverlappingUnlimited(String memberKey, LocalDate startDate) {
		LocalDate endDate = Purchase.unlimitedEndDate(startDate);
		boolean overlaps = purchases.findByMemberKey(memberKey).stream()
				.anyMatch(existing -> existing.isUnlimitedOverlapping(startDate, endDate));
		if (overlaps) {
			throw new MembershipException(ErrorCode.UNLIMITED_MEMBERSHIP_ALREADY_ACTIVE,
					"Member already has an unlimited membership overlapping " + startDate + " to " + endDate);
		}
	}

	private void compensate(Purchase pending) {
		purchases.delete(pending.id());
		plans.releaseSlot(pending.planId());
	}
}