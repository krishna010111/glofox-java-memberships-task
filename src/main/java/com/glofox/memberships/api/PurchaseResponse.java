package com.glofox.memberships.api;

import com.glofox.memberships.domain.Purchase;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record PurchaseResponse(
		UUID id,
		String memberName,
		UUID planId,
		String planName,
		String planType,
		int amountCents,
		Integer credits,
		LocalDate startDate,
		LocalDate endDate,
		String status,
		String paymentTransactionId,
		Instant createdAt) {

	static PurchaseResponse from(Purchase purchase) {
		return new PurchaseResponse(
				purchase.id(),
				purchase.memberName(),
				purchase.planId(),
				purchase.planName(),
				purchase.planType().wireValue(),
				purchase.amountCents(),
				purchase.credits(),
				purchase.startDate(),
				purchase.endDate(),
				purchase.status().wireValue(),
				purchase.paymentTransactionId(),
				purchase.createdAt());
	}
}
