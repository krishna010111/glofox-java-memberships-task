package com.glofox.memberships.api;

import com.glofox.memberships.domain.ErrorCode;
import com.glofox.memberships.domain.MembershipException;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * Maps errors to RFC 9457 problem details ({@code application/problem+json}) with a
 * machine-readable {@code code} and, for validation failures, a per-field {@code errors} list.
 *
 * <p>The domain only knows {@link ErrorCode}s; HTTP status choice lives here. This is the single place
 * error responses are built: framework errors (405, 415, unknown route) and unexpected exceptions also
 * come through here, so every error has the same shape and a {@code code}. Ordered first so no other
 * exception handler can take over part of that job.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ApiExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

	static HttpStatus statusFor(ErrorCode code) {
		return switch (code) {
			case VALIDATION_FAILED, MALFORMED_REQUEST -> HttpStatus.BAD_REQUEST;
			// Well-formed request that refers to something that cannot be bought.
			case PLAN_NOT_FOUND, PLAN_INACTIVE, START_DATE_IN_PAST, START_DATE_TOO_FAR -> HttpStatus.UNPROCESSABLE_CONTENT;
			// Conflicts with current state; may succeed later (e.g. other membership ends, slot freed).
			case UNLIMITED_MEMBERSHIP_ALREADY_ACTIVE, PLAN_SOLD_OUT -> HttpStatus.CONFLICT;
			case PAYMENT_DECLINED -> HttpStatus.PAYMENT_REQUIRED;
			case PAYMENT_GATEWAY_ERROR -> HttpStatus.BAD_GATEWAY;
			case PURCHASE_NOT_FOUND -> HttpStatus.NOT_FOUND;
		};
	}

	@ExceptionHandler(MembershipException.class)
	ResponseEntity<ProblemDetail> handleMembership(MembershipException e) {
		ProblemDetail problem = problem(e.code(), e.getMessage());
		if (!e.fieldErrors().isEmpty()) {
			List<Map<String, String>> errors = e.fieldErrors().stream()
					.map(error -> Map.of("field", error.field(), "message", error.message()))
					.toList();
			problem.setProperty("errors", errors);
		}
		return ResponseEntity.status(problem.getStatus()).body(problem);
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	ResponseEntity<ProblemDetail> handleUnreadable(HttpMessageNotReadableException e) {
		ProblemDetail problem = problem(ErrorCode.MALFORMED_REQUEST, "Request body is missing or is not valid JSON");
		return ResponseEntity.status(problem.getStatus()).body(problem);
	}

	/** A non-UUID purchase id cannot match any purchase, so it is reported as not found. */
	@ExceptionHandler(MethodArgumentTypeMismatchException.class)
	ResponseEntity<ProblemDetail> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
		ProblemDetail problem = problem(ErrorCode.PURCHASE_NOT_FOUND, "Purchase " + e.getValue() + " not found");
		return ResponseEntity.status(problem.getStatus()).body(problem);
	}

	/**
	 * Everything not handled above. Spring's own web exceptions (405, 415, unknown route, ...) already
	 * carry a status and problem body, so we keep those and add a code derived from the status. Anything
	 * else is a bug: log it and return a generic 500 without internal details.
	 */
	@ExceptionHandler(Exception.class)
	ResponseEntity<ProblemDetail> handleOther(Exception e) {
		if (e instanceof ErrorResponse frameworkError) {
			ProblemDetail problem = frameworkError.getBody();
			HttpStatus status = HttpStatus.resolve(frameworkError.getStatusCode().value());
			problem.setProperty("code", status != null ? status.name() : "HTTP_" + problem.getStatus());
			return ResponseEntity.status(frameworkError.getStatusCode())
					.headers(frameworkError.getHeaders())
					.body(problem);
		}
		log.error("Unhandled exception", e);
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected error");
		problem.setTitle(HttpStatus.INTERNAL_SERVER_ERROR.getReasonPhrase());
		problem.setProperty("code", "INTERNAL_ERROR");
		return ResponseEntity.internalServerError().body(problem);
	}

	private static ProblemDetail problem(ErrorCode code, String detail) {
		HttpStatus status = statusFor(code);
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
		problem.setTitle(status.getReasonPhrase());
		problem.setProperty("code", code.name());
		return problem;
	}
}