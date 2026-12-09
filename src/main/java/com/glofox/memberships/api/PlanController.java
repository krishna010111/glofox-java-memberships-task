package com.glofox.memberships.api;

import com.glofox.memberships.service.PurchaseService;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/plans")
public class PlanController {

	private final PurchaseService purchaseService;

	public PlanController(PurchaseService purchaseService) {
		this.purchaseService = purchaseService;
	}

	/** Wrapped in {"data": [...]} so pagination or metadata can be added later without breaking clients. */
	@GetMapping
	public Map<String, List<PlanResponse>> listPlans() {
		return Map.of("data", purchaseService.listPlans().stream().map(PlanResponse::from).toList());
	}
}
