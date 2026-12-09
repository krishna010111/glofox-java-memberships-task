package com.glofox.memberships.domain;

public enum PurchaseStatus {
	/** Inventory and the member's unlimited "slot" are held; payment not yet confirmed. */
	PENDING_PAYMENT("pending_payment"),
	/** Payment succeeded. */
	CONFIRMED("confirmed");

	private final String wireValue;

	PurchaseStatus(String wireValue) {
		this.wireValue = wireValue;
	}

	public String wireValue() {
		return wireValue;
	}
}
