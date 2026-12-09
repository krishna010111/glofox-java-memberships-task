package com.glofox.memberships.service;

import static com.glofox.memberships.config.SeedData.LAUNCH_PROMO_PACK_ID;
import static com.glofox.memberships.config.SeedData.LEGACY_PLAN_ID;
import static com.glofox.memberships.config.SeedData.MONTHLY_UNLIMITED_ID;
import static com.glofox.memberships.config.SeedData.TEN_CLASS_PACK_ID;
import static com.glofox.memberships.support.TestFixture.TODAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.glofox.memberships.domain.ErrorCode;
import com.glofox.memberships.domain.MembershipException;
import com.glofox.memberships.domain.PlanType;
import com.glofox.memberships.domain.Purchase;
import com.glofox.memberships.domain.PurchaseStatus;
import com.glofox.memberships.support.StubPaymentGateway;
import com.glofox.memberships.storage.memory.InMemoryPlanStore;
import com.glofox.memberships.storage.memory.InMemoryPurchaseStore;
import com.glofox.memberships.support.TestFixture;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** Business rules, exercised directly against the service with real in-memory stores. */
class PurchaseServiceTest {

	private static void assertFailsWith(ErrorCode code, Executable action) {
		assertThatThrownBy(action::execute)
				.isInstanceOf(MembershipException.class)
				.extracting(e -> ((MembershipException) e).code())
				.isEqualTo(code);
	}

	@Nested
	class SuccessfulPurchase {

		@Test
		void recordsConfirmedPurchaseWithPlanSnapshotAndChargedAmount() {
			TestFixture f = new TestFixture();

			Purchase purchase = f.buy("Alice", MONTHLY_UNLIMITED_ID, TODAY);

			assertThat(purchase.status()).isEqualTo(PurchaseStatus.CONFIRMED);
			assertThat(purchase.amountCents()).isEqualTo(8_000);
			assertThat(purchase.planName()).isEqualTo("Monthly Unlimited");
			assertThat(purchase.planType()).isEqualTo(PlanType.UNLIMITED);
			assertThat(purchase.startDate()).isEqualTo(TODAY);
			assertThat(purchase.endDate()).isEqualTo(LocalDate.of(2026, 9, 30));
			assertThat(purchase.paymentTransactionId()).startsWith("txn-");
			assertThat(f.service.getPurchase(purchase.id())).isEqualTo(purchase);
		}

		@Test
		void packPurchaseCarriesCreditsAndNoEndDate() {
			TestFixture f = new TestFixture();

			Purchase purchase = f.buy("Alice", TEN_CLASS_PACK_ID, TODAY);

			assertThat(purchase.credits()).isEqualTo(10);
			assertThat(purchase.endDate()).isNull();
		}

		@Test
		void promoPurchaseDecrementsInventory() {
			TestFixture f = new TestFixture();

			f.buy("Alice", LAUNCH_PROMO_PACK_ID, TODAY);

			assertThat(f.promoSlotsLeft()).isEqualTo(4);
		}
	}

	@Nested
	class Validation {

		@Test
		void rejectsUnknownPlan() {
			TestFixture f = new TestFixture();
			assertFailsWith(ErrorCode.PLAN_NOT_FOUND, () -> f.buy("Alice", UUID.randomUUID(), TODAY));
			assertThat(f.gateway.calls()).isZero();
		}

		@Test
		void rejectsInactivePlanWithoutCharging() {
			TestFixture f = new TestFixture();
			assertFailsWith(ErrorCode.PLAN_INACTIVE, () -> f.buy("Alice", LEGACY_PLAN_ID, TODAY));
			assertThat(f.gateway.calls()).isZero();
		}

		@Test
		void rejectsStartDateInThePastButAcceptsToday() {
			TestFixture f = new TestFixture();
			assertFailsWith(ErrorCode.START_DATE_IN_PAST, () -> f.buy("Alice", TEN_CLASS_PACK_ID, TODAY.minusDays(1)));
			assertThat(f.buy("Alice", TEN_CLASS_PACK_ID, TODAY).status()).isEqualTo(PurchaseStatus.CONFIRMED);
		}

		@Test
		void rejectsStartDateMoreThanAYearAheadButAcceptsTheLimit() {
			TestFixture f = new TestFixture();
			assertFailsWith(ErrorCode.START_DATE_TOO_FAR,
					() -> f.buy("Alice", MONTHLY_UNLIMITED_ID, TODAY.plusDays(366)));
			assertFailsWith(ErrorCode.START_DATE_TOO_FAR,
					() -> f.buy("Alice", MONTHLY_UNLIMITED_ID, LocalDate.MAX));
			assertThat(f.buy("Alice", MONTHLY_UNLIMITED_ID, TODAY.plusDays(365)).status())
					.isEqualTo(PurchaseStatus.CONFIRMED);
		}

		@Test
		void unknownPurchaseIdIsNotFound() {
			TestFixture f = new TestFixture();
			assertFailsWith(ErrorCode.PURCHASE_NOT_FOUND, () -> f.service.getPurchase(UUID.randomUUID()));
		}
	}

	@Nested
	class OneActiveUnlimitedPerMember {

		@Test
		void rejectsSecondUnlimitedOverlappingTheFirst() {
			TestFixture f = new TestFixture();
			f.buy("Alice", MONTHLY_UNLIMITED_ID, TODAY);

			assertFailsWith(ErrorCode.UNLIMITED_MEMBERSHIP_ALREADY_ACTIVE,
					() -> f.buy("Alice", MONTHLY_UNLIMITED_ID, TODAY.plusDays(15)));
			assertThat(f.gateway.calls()).isEqualTo(1);
		}

		@Test
		void rejectsUnlimitedStartingBeforeAndOverlappingAnExistingOne() {
			TestFixture f = new TestFixture();
			f.buy("Alice", MONTHLY_UNLIMITED_ID, TODAY.plusDays(20));

			assertFailsWith(ErrorCode.UNLIMITED_MEMBERSHIP_ALREADY_ACTIVE,
					() -> f.buy("Alice", MONTHLY_UNLIMITED_ID, TODAY));
		}

		@Test
		void memberIdentityIgnoresCaseAndSurroundingWhitespace() {
			TestFixture f = new TestFixture();
			f.buy("Alice", MONTHLY_UNLIMITED_ID, TODAY);

			assertFailsWith(ErrorCode.UNLIMITED_MEMBERSHIP_ALREADY_ACTIVE,
					() -> f.buy("  aLiCe ", MONTHLY_UNLIMITED_ID, TODAY));
			// Unicode spaces (here an em space) count as surrounding whitespace too.
			assertFailsWith(ErrorCode.UNLIMITED_MEMBERSHIP_ALREADY_ACTIVE,
					() -> f.buy("Alice\u2003", MONTHLY_UNLIMITED_ID, TODAY));
		}

		@Test
		void allowsBackToBackMonthStartingTheDayAfterTheCurrentOneEnds() {
			TestFixture f = new TestFixture();
			Purchase september = f.buy("Alice", MONTHLY_UNLIMITED_ID, TODAY);

			Purchase october = f.buy("Alice", MONTHLY_UNLIMITED_ID, september.endDate().plusDays(1));

			assertThat(october.startDate()).isEqualTo(LocalDate.of(2026, 10, 1));
		}

		@Test
		void otherMembersAndPackPurchasesAreUnaffected() {
			TestFixture f = new TestFixture();
			f.buy("Alice", MONTHLY_UNLIMITED_ID, TODAY);

			f.buy("Bob", MONTHLY_UNLIMITED_ID, TODAY);
			f.buy("Alice", TEN_CLASS_PACK_ID, TODAY);
			f.buy("Alice", TEN_CLASS_PACK_ID, TODAY);

			assertThat(f.purchasesOf("Alice")).hasSize(3);
		}
	}

	@Nested
	class PromoInventory {

		@Test
		void sellsExactlyFiveThenReportsSoldOut() {
			TestFixture f = new TestFixture();
			for (int i = 0; i < 5; i++) {
				f.buy("Member " + i, LAUNCH_PROMO_PACK_ID, TODAY);
			}

			assertFailsWith(ErrorCode.PLAN_SOLD_OUT, () -> f.buy("Late", LAUNCH_PROMO_PACK_ID, TODAY));
			assertThat(f.promoSlotsLeft()).isZero();
			assertThat(f.purchasesOf("Late")).isEmpty();
			assertThat(f.gateway.calls()).as("sold-out buyer is never charged").isEqualTo(5);
		}
	}

	@Nested
	class PaymentFailure {

		@Test
		void declinedPaymentLeavesNoPurchaseAndRestoresPromoSlot() {
			TestFixture f = new TestFixture(StubPaymentGateway.alwaysSucceeds().declineAll());

			assertFailsWith(ErrorCode.PAYMENT_DECLINED, () -> f.buy("Alice", LAUNCH_PROMO_PACK_ID, TODAY));

			assertThat(f.purchasesOf("Alice")).isEmpty();
			assertThat(f.promoSlotsLeft()).isEqualTo(5);
		}

		@Test
		void unexpectedGatewayErrorAlsoRollsBack() {
			TestFixture f = new TestFixture(
					StubPaymentGateway.alwaysSucceeds().throwing(new IllegalStateException("timeout")));

			assertFailsWith(ErrorCode.PAYMENT_GATEWAY_ERROR, () -> f.buy("Alice", LAUNCH_PROMO_PACK_ID, TODAY));

			assertThat(f.purchasesOf("Alice")).isEmpty();
			assertThat(f.promoSlotsLeft()).isEqualTo(5);
		}

		@Test
		void storageFailureAfterSuccessfulChargeKeepsTheReservation() {
			// Once the card is charged we must not release the slot or delete the record.
			InMemoryPurchaseStore failingOnConfirm = new InMemoryPurchaseStore() {
				@Override
				public void save(Purchase purchase) {
					if (purchase.status() == PurchaseStatus.CONFIRMED) {
						throw new IllegalStateException("database down");
					}
					super.save(purchase);
				}
			};
			InMemoryPlanStore plans = new InMemoryPlanStore();
			PurchaseService service = new PurchaseService(plans, failingOnConfirm,
					StubPaymentGateway.alwaysSucceeds(), new MemberLocks(), TestFixture.CLOCK);

			assertThatThrownBy(() -> service.purchase(new PurchaseCommand("Alice", LAUNCH_PROMO_PACK_ID, TODAY)))
					.isInstanceOf(IllegalStateException.class);

			assertThat(failingOnConfirm.findByMemberKey("alice"))
					.singleElement()
					.extracting(Purchase::status)
					.isEqualTo(PurchaseStatus.PENDING_PAYMENT);
			assertThat(plans.findById(LAUNCH_PROMO_PACK_ID).orElseThrow().remainingSlots()).isEqualTo(4);
		}

		@Test
		void failedUnlimitedPurchaseDoesNotBlockARetry() {
			// First call declined, second succeeds: the pending reservation must not linger.
			TestFixture f = new TestFixture(StubPaymentGateway.alwaysSucceeds().declineWhen(call -> call == 1));

			assertFailsWith(ErrorCode.PAYMENT_DECLINED, () -> f.buy("Alice", MONTHLY_UNLIMITED_ID, TODAY));
			Purchase retry = f.buy("Alice", MONTHLY_UNLIMITED_ID, TODAY);

			assertThat(retry.status()).isEqualTo(PurchaseStatus.CONFIRMED);
			assertThat(f.purchasesOf("Alice")).containsExactly(retry);
		}
	}
}