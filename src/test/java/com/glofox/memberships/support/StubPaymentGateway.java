package com.glofox.memberships.support;

import com.glofox.memberships.payment.PaymentGateway;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntPredicate;

/** Test gateway: decides per call (by call number) whether to succeed, and can simulate latency. */
public class StubPaymentGateway implements PaymentGateway {

	private final AtomicInteger calls = new AtomicInteger();
	private volatile IntPredicate declineWhen = call -> false;
	private volatile RuntimeException errorToThrow;
	private volatile long latencyMillis;

	public static StubPaymentGateway alwaysSucceeds() {
		return new StubPaymentGateway();
	}

	public StubPaymentGateway declineAll() {
		return declineWhen(call -> true);
	}

	public StubPaymentGateway declineWhen(IntPredicate predicate) {
		this.declineWhen = predicate;
		return this;
	}

	public StubPaymentGateway throwing(RuntimeException error) {
		this.errorToThrow = error;
		return this;
	}

	public StubPaymentGateway withLatency(long millis) {
		this.latencyMillis = millis;
		return this;
	}

	public int calls() {
		return calls.get();
	}

	@Override
	public PaymentResult charge(int amountCents, String memberName) {
		int call = calls.incrementAndGet();
		if (latencyMillis > 0) {
			try {
				Thread.sleep(latencyMillis);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
		if (errorToThrow != null) {
			throw errorToThrow;
		}
		if (declineWhen.test(call)) {
			throw new PaymentFailedException("card declined");
		}
		return new PaymentResult("txn-" + UUID.randomUUID());
	}
}
