package com.glofox.memberships.api;

import com.glofox.memberships.domain.MembershipException;
import com.glofox.memberships.domain.MembershipException.FieldError;
import com.glofox.memberships.service.PurchaseCommand;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Wire format of a purchase request. Fields are plain strings so that a bad id or date produces a
 * clear per-field validation error rather than a generic deserialization failure.
 */
public record PurchaseRequest(String memberName, String planId, String startDate) {

	static final int MAX_MEMBER_NAME_LENGTH = 100;
	private static final Pattern UUID_PATTERN =
			Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

	/** Checks shape (present, well-formed) and converts to a command. Business rules live in the service. */
	public PurchaseCommand toCommand() {
		List<FieldError> errors = new ArrayList<>();

		String name = memberName == null ? null : memberName.strip(); // strip() also removes Unicode spaces; trim() only removes ASCII ones
		if (name == null || name.isEmpty()) {
			errors.add(new FieldError("member_name", "must not be blank"));
		} else if (name.length() > MAX_MEMBER_NAME_LENGTH) {
			errors.add(new FieldError("member_name", "must be at most " + MAX_MEMBER_NAME_LENGTH + " characters"));
		}

		UUID plan = null;
		if (planId == null || planId.isBlank()) {
			errors.add(new FieldError("plan_id", "is required"));
		} else if (!UUID_PATTERN.matcher(planId).matches()) {
			errors.add(new FieldError("plan_id", "must be a UUID"));
		} else {
			plan = UUID.fromString(planId);
		}

		LocalDate start = null;
		if (startDate == null || startDate.isBlank()) {
			errors.add(new FieldError("start_date", "is required"));
		} else {
			try {
				// ISO_LOCAL_DATE is strict: rejects 2026-02-30 and timestamps.
				start = LocalDate.parse(startDate, DateTimeFormatter.ISO_LOCAL_DATE);
			} catch (DateTimeParseException e) {
				errors.add(new FieldError("start_date", "must be a valid calendar date in YYYY-MM-DD format"));
			}
		}

		if (!errors.isEmpty()) {
			throw MembershipException.validation(errors);
		}
		return new PurchaseCommand(name, plan, start);
	}
}