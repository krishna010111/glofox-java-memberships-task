package com.glofox.memberships.domain;

import java.util.List;

/** A business-rule or validation failure, carrying a machine-readable code. */
public class MembershipException extends RuntimeException {

	private final ErrorCode code;
	private final List<FieldError> fieldErrors;

	public MembershipException(ErrorCode code, String message) {
		this(code, message, List.of(), null);
	}

	public MembershipException(ErrorCode code, String message, Throwable cause) {
		this(code, message, List.of(), cause);
	}

	public MembershipException(ErrorCode code, String message, List<FieldError> fieldErrors, Throwable cause) {
		super(message, cause);
		this.code = code;
		this.fieldErrors = List.copyOf(fieldErrors);
	}

	public static MembershipException validation(List<FieldError> fieldErrors) {
		return new MembershipException(ErrorCode.VALIDATION_FAILED, "Request validation failed", fieldErrors, null);
	}

	public ErrorCode code() {
		return code;
	}

	public List<FieldError> fieldErrors() {
		return fieldErrors;
	}

	public record FieldError(String field, String message) {
	}
}
