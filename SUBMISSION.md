# Submission notes

## Time spent

Approximately: 3 hours

## Assumptions

- **Member identity** is `member_name`, compared ignoring case and surrounding whitespace, including Unicode spaces (`"Alice"` and `" alice "` are the same member). The name is stored as sent, minus surrounding whitespace. The only per-member rule is the unlimited one; a member can buy any number of packs.
- **"Active unlimited"** is about dates, not just status. An unlimited purchase covers `start_date` through `end_date = start_date + 1 month − 1 day` (inclusive). A member cannot hold two unlimited memberships whose periods share a day. Buying next month in advance (starting the day after the current one ends) is allowed. Because the rule compares periods rather than "today", it doesn't depend on when the request arrives, and a future-dated purchase still blocks an overlapping one. At month-end, `java.time` clamps to the last valid day, so starts on 28–31 January all end on 27 February; a known quirk of "one calendar month".
- **`start_date`** must be today or later, and at most 365 days ahead. I chose not to allow backdating: a member buying online rarely means to pay for days that have already passed, so a past date is more likely a client-side mistake. A studio that needs backdating (e.g. staff recording an earlier start) could allow it for staff only. The upper limit is a sensible business rule, and it also stops absurd dates (e.g. year 999999999) from breaking date arithmetic.
- **Packs** don't expire (no expiry was specified), so they have no `end_date`.
- **Amount charged** is the plan price at purchase time. The purchase stores a snapshot of the plan (name, type, price, credits), so later plan changes don't rewrite history.
- Only `PaymentFailedException` counts as a **decline** (402). Any other exception from the gateway is treated as a gateway error that made no charge (502, see gaps). Note that the provided `PaymentGateway` port documents `PaymentFailedException` for both declines *and* gateway errors, so an outage reported that way also surfaces as 402. Telling them apart needs a richer failure type from the port (see gaps).

## API / design choices

**Endpoints and wire format**
- `snake_case` JSON throughout. Amounts are integer cents (`price_cents`, `amount_cents`) and dates are `YYYY-MM-DD`.
- `GET /v1/plans` returns `{"data": [...]}` so pagination or metadata can be added later without a breaking change. `credits` / `remaining_slots` are `null` when they don't apply.
- `POST /v1/memberships/purchases` returns `201` with a `Location` header and the full purchase.
- Every error uses RFC 9457 problem details (`application/problem+json`) plus a machine-readable `code`, including framework errors (405, 415, unknown route) and unexpected failures (500, with no internal details). Validation errors list every bad field in `errors[]`, so a client can fix them all in one go.

| Situation | Status | `code` |
|---|---|---|
| Missing/blank/malformed fields | 400 | `VALIDATION_FAILED` |
| Body isn't JSON | 400 | `MALFORMED_REQUEST` |
| Unknown plan, inactive plan, start date in the past or more than a year ahead | 422 | `PLAN_NOT_FOUND`, `PLAN_INACTIVE`, `START_DATE_IN_PAST`, `START_DATE_TOO_FAR` |
| Overlapping unlimited, promo sold out | 409 | `UNLIMITED_MEMBERSHIP_ALREADY_ACTIVE`, `PLAN_SOLD_OUT` |
| Card declined | 402 | `PAYMENT_DECLINED` |
| Gateway error | 502 | `PAYMENT_GATEWAY_ERROR` |
| Unknown purchase id (including non-UUID ids) | 404 | `PURCHASE_NOT_FOUND` |
| Framework errors (wrong method, wrong content type, unknown route) | 405 / 415 / 404 | the status name, e.g. `METHOD_NOT_ALLOWED` |
| Unexpected error (a bug) | 500 | `INTERNAL_ERROR` |

An unknown `plan_id` is a 422, not a 404: the URL exists, but the body refers to something that can't be bought. 409 is used for state that might change later (a slot is freed, a membership ends).

**Layers and where the rules live**
- `api` is a thin adapter. It checks request *shape* (present, parseable), maps to/from JSON, and maps error codes to HTTP statuses. No business rules.
- `service.PurchaseService` owns every business rule: plan exists and is active, start date, one unlimited per member, and the purchase flow.
- `storage` holds the ports (`PlanStore`, `PurchaseStore`), with in-memory implementations in `storage.memory`. Storage knows nothing about rules. It does provide the one primitive that must be atomic, `tryReserveSlot`, because atomicity belongs to whatever does the storing. In SQL this becomes `UPDATE plans SET remaining_slots = remaining_slots - 1 WHERE id = ? AND remaining_slots > 0` and a check on the affected row count.
- `domain` has immutable records (`Plan`, `Purchase`) and `ErrorCode`, with no Spring or HTTP dependencies.

**Purchase flow and concurrency: reserve → charge → confirm or compensate**
1. **Reserve**, under a lock held only for this member. Check for an overlapping unlimited, atomically take a promo slot (`ConcurrentHashMap.computeIfPresent`), and save the purchase as `PENDING_PAYMENT`. The pending record is what stops a second concurrent request from the same member from passing the unlimited check.
2. **Charge** the gateway *outside* any lock. A slow gateway never blocks other members or the inventory.
3. **Confirm** (status `CONFIRMED`, transaction id stored), or **compensate** on failure: delete the pending record and return the slot. No purchase remains and inventory ends where it started. Compensation only covers the charge call itself. Once the card has been charged, a failure to save the confirmation leaves the pending purchase and its slot in place for reconciliation, because releasing them would mean taking money without recording what it paid for. While a payment is in flight, `GET` on the purchase shows `status: "pending_payment"`.

Rejected alternatives:
- One global `synchronized` block around the whole purchase. Correct, but it serialises every purchase behind the payment call.
- Charging first and then checking inventory. That risks charging someone for a slot that's gone, which then needs a refund.

Trade-off: while a payment is in flight, its slot is held. A concurrent buyer can see "sold out" for a slot that is later released because the payment failed. That's the same behaviour as a ticket hold, and better than overselling.

**Testability**: "today" comes from an injected `Clock`, and the payment gateway is a port, so tests swap both.

## Tests

What I covered and why (36 tests, 48 executions because the 3 race tests repeat 5×; `./gradlew test`, a few seconds):

- **`PurchaseServiceTest`**: every business rule against the real service and in-memory stores, with no Spring, so the tests are fast and pin down behaviour. Covers inactive/unknown plan (and that the gateway is never called), past start date, unlimited overlap in both directions, case-insensitive member identity, back-to-back months allowed, promo sells exactly 5, and payment decline / gateway error leave no purchase and restore the slot. Also checks that a failed unlimited purchase doesn't block a retry, which would happen if the pending record leaked, and that a storage failure *after* a successful charge keeps the reservation instead of rolling it back.
- **`PurchaseConcurrencyTest`**: the highest-risk area. 40 threads released together by a latch, with gateway latency to widen the race window, each run 5 times. Checks that exactly 5 promo buyers succeed and only they are charged; that the same member racing for unlimited gets exactly one; and that with half the payments declined mid-race, `confirmed + remaining == 5` and nothing is left pending.
- **`InMemoryPlanStoreTest`**: stress test of the atomic reserve (80k attempts on 50k slots across 16 threads). I checked it by temporarily replacing the implementation with a naive read-then-write: this test failed 3 times out of 3. The service-level race test is probabilistic (on one machine it caught that naive version only once in 15 runs), which is why both exist.
- **`PurchaseApiTest`**: the HTTP contract through MockMvc with a mocked gateway. Covers snake_case fields, 201 + `Location`, fetching by id, 404s, multi-field 400s (including Unicode-blank and over-long names), malformed JSON, 422/409 mapping, framework errors and unexpected 500s keeping the same error shape, and that a 402 decline leaves promo inventory unchanged as seen through `GET /v1/plans`.

## Known gaps / what I would do next

- **Ambiguous gateway failures.** A timeout may have charged the card. Today that's treated as "not charged" and rolled back. In production I'd keep the purchase as `PAYMENT_UNKNOWN`, keep the slot held, and reconcile with the provider, using an idempotency key on the charge.
- **Crash between reserve and confirm** leaves a `PENDING_PAYMENT` purchase holding a slot. With a real store, a sweeper would expire stale pending purchases.
- **`Idempotency-Key`** on POST, so client retries don't double-charge. The reservation step is the natural place to dedupe.
- **Cancel endpoint** (restores promo inventory via `releaseSlot`), and listing purchases with pagination.
- **Decline vs outage from the gateway.** I'd extend the port's failure type with a reason (declined / unavailable / unknown) so outages map to 502 and unknown outcomes to reconciliation.
- **Real member ids.** Names are a poor identity.
- **Database version.** A transaction around the reserve step plus the conditional `UPDATE` above. For the unlimited rule: `SELECT ... FOR UPDATE` on a member row, or a Postgres exclusion constraint on `(member_id, daterange)` for unlimited plans.
- `MemberLocks` never evicts entries. That's fine in memory here, but it would need striped locks or eviction at scale.

## AI tools used (optional)

- Claude