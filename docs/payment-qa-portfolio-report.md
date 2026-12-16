# Payment Webhook QA Portfolio Report

## 1. Executive Summary & Objective

The payment webhook sandbox provides a localhost-only simulation of a payment gateway. It validates reconciliation behaviour without receiving production traffic or communicating with an external payment provider.

The QA objective is to prove that signed payment signals are authenticated, classified before an invoice is changed, and recorded in a durable ledger. The checks cover exact payments, malformed authentication, underpayments, overpayments, orphaned invoices, and idempotent retries.

## 2. Architecture & Security Preconditions

### Local-only sandbox

`PaymentWebhookSandbox` starts only when the `payment.qa.sandbox` JVM property or the `PAYMENT_QA_SANDBOX` environment variable is `true`, and binds Javalin to `127.0.0.1`. The `qa-sandbox` Maven profile passes the JVM property to the forked app process (`mvn javafx:run -Pqa-sandbox`). Its test endpoint is `POST /qa/mock-webhook`; it is not part of the production payment path.

### Endpoint security

Every request must include an `X-Signature` header containing the lowercase hexadecimal HMAC-SHA256 of the exact UTF-8 request body. The sandbox calculates the same digest using `payment.qa.secret` (or the `PAYMENT_QA_SECRET` environment variable), rejects a missing or incorrect signature before parsing or writing the payload, and compares signatures in constant time. There is no default secret: if neither value is set, the sandbox logs why and does not start.

### Immutable reconciliation ledger

Each accepted webhook attempt is recorded in SQLite's `payment_events` ledger with its invoice number, amount, source, state, message identifier, a bounded copy of the body (at most 2 KB), and processing time. Application code only inserts events; it does not update prior ledger entries.

The `message_id` column has a `UNIQUE` constraint. `PaymentEventDao` treats a uniqueness violation as an already-processed event, commits no new row, and never repeats the invoice update. This is the idempotency guarantee used by the IMAP receipt path.

### State separation and transactional update

`PaymentEventDao.recordEvent()` classifies against the invoice's *remaining* balance, not just its original total. Prior `MATCHED` and `PARTIAL` events for the same invoice reduce that balance, so a partial payment followed by the remainder correctly completes the invoice.

| Condition | Ledger status | Invoice action |
| --- | --- | --- |
| Amount equals the remaining balance | `MATCHED` | Mark Paid after the event inserts |
| Positive amount below the remaining balance | `PARTIAL` | No status update |
| Non-positive, above the remaining balance, or invoice already covered | `REJECTED` | No status update |
| Invoice not found | `UNMATCHED` | No status update |

The ledger insert and the `MATCHED` invoice update share one SQLite transaction. The invoice update is guarded by a successful event insert, so a duplicate cannot repeat it.

## 3. Test Execution Matrix

The verified pass used `INV-SAMPLE-001` for 550.00 and HMAC-signed JSON sent to the local endpoint. The initial test database did not contain that invoice, so a dedicated local QA client and invoice were created before the verified pass.

| # | Scenario | Input | Expected result | Observed result | Verification |
| --- | --- | --- | --- | --- | --- |
| 1 | Happy path | `INV-SAMPLE-001`, 550.00, valid HMAC | HTTP 200; `MATCHED`; invoice Paid | HTTP 200, `{"status":"MATCHED","invoicePaid":true}` | Verified—the invoice became `Paid` and a `MATCHED` ledger row was inserted. |
| 2 | Security | Correct payload with corrupt HMAC | HTTP 401; no database record | HTTP 401, `{"error":"invalid signature"}` | Verified—no additional ledger row was created. |
| 3 | Boundary: underpayment | `INV-SAMPLE-001`, 200.00, valid HMAC | HTTP 200; `PARTIAL`; no invoice mutation | HTTP 200, `{"status":"PARTIAL",...}` | Verified—the `PARTIAL` event was inserted and the handler made no invoice update. |
| 4 | Adversarial: overpayment | `INV-SAMPLE-001`, 9999.00, valid HMAC | HTTP 422; `REJECTED`; no invoice mutation | HTTP 422, `{"status":"REJECTED",...}` | Verified—the `REJECTED` event was inserted and the handler made no invoice update. |
| 5 | Orphan | `INV-ORPHAN-999`, 100.00, valid HMAC | HTTP 404; `UNMATCHED` | HTTP 404, `{"status":"UNMATCHED",...}` | Verified—an `UNMATCHED` ledger row was inserted. |
| 6 | Idempotency | Reuse the same valid `messageId` on two otherwise identical requests | First request accepted; second HTTP 200, `DUPLICATE`; one ledger row; one invoice mutation | First: HTTP 200, `MATCHED`; replay: HTTP 200, `DUPLICATE` | Verified—one `message_id` ledger row was present and the invoice was marked `Paid` once. |

> The happy-path request was sent first, so the invoice was already `Paid` during scenarios 3 and 4. With cumulative reconciliation those later signals are now classified `REJECTED` rather than `PARTIAL`/overpayment, because no balance remains. The automated suite (`PaymentEventDaoTest`) now runs each scenario against an isolated temporary database, covering partial-then-remainder completion, duplicate message ids, overpayment rejection, and invoice-number reuse.

## 4. Idempotency Verification

The sandbox accepts an optional `messageId` in the signed JSON payload and uses a generated QA UUID only when the value is absent. It now returns HTTP 200 with `{"status":"DUPLICATE"}` when `RecordResult.inserted()` is `false`.

The duplicate check used a fresh 550.00 invoice and `messageId` `qa-duplicate-portfolio-001`. The first delivery returned `MATCHED` with `invoicePaid: true`; the replay returned `DUPLICATE`. A direct SQLite check confirmed exactly one matching `payment_events` row and a final invoice status of `Paid`.

## 5. Reproducibility Notes

- Set an explicit QA secret before enabling the sandbox, for example `PAYMENT_QA_SECRET=... mvn javafx:run -Pqa-sandbox`, and sign requests with the same value.
- The harness URL must be the plain string `http://127.0.0.1:7000/qa/mock-webhook`; Markdown-link syntax is not valid Python URL input.
- Use an invoice with a 550.00 total that is open before the exact-payment scenario.
- Run against a disposable local QA database or clean up QA ledger entries afterward; the test intentionally persists the accepted scenarios as audit evidence.
- The sandbox was stopped after the verification pass.
