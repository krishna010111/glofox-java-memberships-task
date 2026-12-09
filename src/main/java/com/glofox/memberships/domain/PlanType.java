package com.glofox.memberships.domain;

public enum PlanType {
	UNLIMITED("unlimited"),
	PACK("pack");

	private final String wireValue;

	PlanType(String wireValue) {
		this.wireValue = wireValue;
	}

	public String wireValue() {
		return wireValue;
	}

	public static PlanType fromWireValue(String value) {
		for (PlanType type : values()) {
			if (type.wireValue.equals(value)) {
				return type;
			}
		}
		throw new IllegalArgumentException("Unknown plan type: " + value);
	}
}
