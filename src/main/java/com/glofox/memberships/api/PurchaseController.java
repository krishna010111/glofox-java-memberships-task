package com.glofox.memberships.api;

import com.glofox.memberships.domain.Purchase;
import com.glofox.memberships.service.PurchaseService;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Thin HTTP adapter: translate JSON to a command, call the service, translate the result back. */
@RestController
@RequestMapping("/v1/memberships/purchases")
public class PurchaseController {

	private final PurchaseService purchaseService;

	public PurchaseController(PurchaseService purchaseService) {
		this.purchaseService = purchaseService;
	}

	@PostMapping
	public ResponseEntity<PurchaseResponse> purchase(@RequestBody PurchaseRequest request) {
		Purchase purchase = purchaseService.purchase(request.toCommand());
		return ResponseEntity
				.created(URI.create("/v1/memberships/purchases/" + purchase.id()))
				.body(PurchaseResponse.from(purchase));
	}

	@GetMapping("/{id}")
	public PurchaseResponse getPurchase(@PathVariable UUID id) {
		return PurchaseResponse.from(purchaseService.getPurchase(id));
	}
}
