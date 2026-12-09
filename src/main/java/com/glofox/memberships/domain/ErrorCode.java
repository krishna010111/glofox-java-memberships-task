
package com.glofox.memberships.domain;

/** Machine-readable error codes. The HTTP layer decides the status code for each. */
public enum ErrorCode {
	VALIDATION_FAILED,
	MALFORMED_REQUEST,
	PLAN_NOT_FOUND,
	PLAN_INACTIVE,
	START_DATE_IN_PAST,
	START_DATE_TOO_FAR,
	UNLIMITED_MEMBERSHIP_ALREADY_ACTIVE,
	PLAN_SOLD_OUT,
	PAYMENT_DECLINED,
	PAYMENT_GATEWAY_ERROR,
	PURCHASE_NOT_FOUND
}
