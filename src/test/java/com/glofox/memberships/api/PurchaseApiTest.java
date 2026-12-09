package com.glofox.memberships.api;

import static com.glofox.memberships.config.SeedData.LAUNCH_PROMO_PACK_ID;
import static com.glofox.memberships.config.SeedData.LEGACY_PLAN_ID;
import static com.glofox.memberships.config.SeedData.MONTHLY_UNLIMITED_ID;
import static com.glofox.memberships.config.SeedData.TEN_CLASS_PACK_ID;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.glofox.memberships.payment.PaymentGateway;
import com.glofox.memberships.payment.PaymentGateway.PaymentFailedException;
import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * The HTTP contract: routes, status codes, snake_case JSON, and the error body shape.
 * The application context (and its in-memory state) is shared between tests, so each test uses a
 * unique member name and compares promo inventory before/after instead of assuming absolute values.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PurchaseApiTest {

	private static final String TOMORROW = LocalDate.now().plusDays(1).toString();

	@Autowired
	private MockMvc mvc;

	@MockitoBean
	private PaymentGateway paymentGateway;

	@BeforeEach
	void paymentsSucceedByDefault() {
		when(paymentGateway.charge(anyInt(), anyString())).thenReturn(new PaymentGateway.PaymentResult("txn-test"));
	}

	private static String uniqueMember() {
		return "Member " + UUID.randomUUID();
	}

	private ResultActions postPurchase(String json) throws Exception {
		return mvc.perform(post("/v1/memberships/purchases").contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private ResultActions postPurchase(String member, Object planId, String startDate) throws Exception {
		return postPurchase("""
				{"member_name": "%s", "plan_id": "%s", "start_date": "%s"}""".formatted(member, planId, startDate));
	}

	private int promoSlotsLeft() throws Exception {
		String body = mvc.perform(get("/v1/plans")).andReturn().getResponse().getContentAsString();
		List<Integer> matches = JsonPath.read(body, "$.data[?(@.id == '%s')].remaining_slots".formatted(LAUNCH_PROMO_PACK_ID));
		return matches.getFirst();
	}

	@Test
	void listsAllSeededPlansIncludingInactiveInSnakeCase() throws Exception {
		mvc.perform(get("/v1/plans"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data", hasSize(4)))
				.andExpect(jsonPath("$.data[*].name", containsInAnyOrder(
						"Monthly Unlimited", "10-Class Pack", "Launch Promo Pack", "Legacy Plan")))
				.andExpect(jsonPath("$.data[?(@.id == '%s')].active".formatted(LEGACY_PLAN_ID)).value(false))
				.andExpect(jsonPath("$.data[?(@.id == '%s')].type".formatted(MONTHLY_UNLIMITED_ID)).value("unlimited"))
				.andExpect(jsonPath("$.data[?(@.id == '%s')].price_cents".formatted(MONTHLY_UNLIMITED_ID)).value(8000))
				.andExpect(jsonPath("$.data[?(@.id == '%s')].credits".formatted(LAUNCH_PROMO_PACK_ID)).value(5));
	}

	@Test
	void purchaseReturns201WithLocationAndCanBeFetched() throws Exception {
		String member = uniqueMember();

		String body = postPurchase(member, MONTHLY_UNLIMITED_ID, TOMORROW)
				.andExpect(status().isCreated())
				.andExpect(header().string("Location", startsWith("/v1/memberships/purchases/")))
				.andExpect(jsonPath("$.member_name").value(member))
				.andExpect(jsonPath("$.plan_id").value(MONTHLY_UNLIMITED_ID.toString()))
				.andExpect(jsonPath("$.amount_cents").value(8000))
				.andExpect(jsonPath("$.start_date").value(TOMORROW))
				.andExpect(jsonPath("$.status").value("confirmed"))
				.andExpect(jsonPath("$.payment_transaction_id").value("txn-test"))
				.andReturn().getResponse().getContentAsString();
		String id = JsonPath.read(body, "$.id");

		mvc.perform(get("/v1/memberships/purchases/" + id))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(id))
				.andExpect(jsonPath("$.amount_cents").value(8000));
	}

	@Test
	void unknownPurchaseIs404ProblemDetail() throws Exception {
		mvc.perform(get("/v1/memberships/purchases/" + UUID.randomUUID()))
				.andExpect(status().isNotFound())
				.andExpect(header().string("Content-Type", "application/problem+json"))
				.andExpect(jsonPath("$.code").value("PURCHASE_NOT_FOUND"));

		mvc.perform(get("/v1/memberships/purchases/not-a-uuid"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("PURCHASE_NOT_FOUND"));
	}

	@Test
	void invalidFieldsAreAllReportedAs400() throws Exception {
		postPurchase("   ", "not-a-uuid", "2026-02-30")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
				.andExpect(jsonPath("$.errors[*].field", containsInAnyOrder("member_name", "plan_id", "start_date")));
	}

	@Test
	void missingFieldsAndMalformedJsonAre400() throws Exception {
		postPurchase("{}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors", hasSize(3)));
		postPurchase("{not json")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
	}

	@Test
	void unicodeBlankAndOverlongMemberNamesAre400() throws Exception {
		postPurchase("\u2003\u3000", MONTHLY_UNLIMITED_ID, TOMORROW)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("member_name"));
		postPurchase("x".repeat(PurchaseRequest.MAX_MEMBER_NAME_LENGTH + 1), MONTHLY_UNLIMITED_ID, TOMORROW)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("member_name"));
	}

	@Test
	void frameworkErrorsUseTheSameProblemShapeWithACode() throws Exception {
		mvc.perform(delete("/v1/plans"))
				.andExpect(status().isMethodNotAllowed())
				.andExpect(header().string("Allow", "GET"))
				.andExpect(header().string("Content-Type", "application/problem+json"))
				.andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
		mvc.perform(post("/v1/memberships/purchases").contentType(MediaType.TEXT_PLAIN).content("hi"))
				.andExpect(status().isUnsupportedMediaType())
				.andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
		mvc.perform(get("/v1/no-such-route"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("NOT_FOUND"));
	}

	@Test
	void unexpectedErrorIs500ProblemWithoutInternalDetails() throws Exception {
		// A gateway breaking its contract (returning null) is a bug on our side of the call.
		when(paymentGateway.charge(anyInt(), anyString())).thenReturn(null);

		postPurchase(uniqueMember(), TEN_CLASS_PACK_ID, TOMORROW)
				.andExpect(status().isInternalServerError())
				.andExpect(header().string("Content-Type", "application/problem+json"))
				.andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
				.andExpect(jsonPath("$.detail").value("Unexpected error"));
	}

	@Test
	void businessRuleViolationsMapToStatusCodes() throws Exception {
		postPurchase(uniqueMember(), LEGACY_PLAN_ID, TOMORROW)
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("PLAN_INACTIVE"));
		postPurchase(uniqueMember(), MONTHLY_UNLIMITED_ID, "+999999999-12-15")
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("START_DATE_TOO_FAR"));
		postPurchase(uniqueMember(), UUID.randomUUID(), TOMORROW)
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("PLAN_NOT_FOUND"));

		String member = uniqueMember();
		postPurchase(member, MONTHLY_UNLIMITED_ID, TOMORROW).andExpect(status().isCreated());
		postPurchase(member, MONTHLY_UNLIMITED_ID, TOMORROW)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("UNLIMITED_MEMBERSHIP_ALREADY_ACTIVE"));
	}

	@Test
	void declinedPaymentIs402AndLeavesInventoryUnchanged() throws Exception {
		when(paymentGateway.charge(anyInt(), anyString())).thenThrow(new PaymentFailedException("insufficient funds"));
		int slotsBefore = promoSlotsLeft();

		postPurchase(uniqueMember(), LAUNCH_PROMO_PACK_ID, TOMORROW)
				.andExpect(status().isPaymentRequired())
				.andExpect(jsonPath("$.code").value("PAYMENT_DECLINED"));

		assertThat(promoSlotsLeft()).isEqualTo(slotsBefore);
	}
}