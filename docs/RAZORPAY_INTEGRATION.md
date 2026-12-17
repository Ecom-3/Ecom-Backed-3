# Razorpay payment integration

## Architecture and state

Razorpay runs inside the existing Payment Service (port 53314). Order Service remains the source of the amount: its `ORDER_CREATED` event creates the internal payment row, and checkout accepts only that order ID. Payment Service stores a Razorpay order binding and verifies a signed browser response against Razorpay's fetched payment and order. Only a captured payment publishes `PAYMENT_SUCCESS`; existing durable events update Order and Fulfillment services. Notification Service resolves the customer profile email over the signed internal customer-email endpoint and uses the existing ZeptoMail SMTP sender.

Payments without Razorpay credentials remain readable and the service starts with online payment capability disabled. Partial credentials or a mode/key-prefix mismatch fail startup. Test and live keys must be kept separate. Do not put secrets in the frontend or source control.

## Environment

Set these in the private environment used by the services:

```env
RAZORPAY_KEY_ID=rzp_test_...
RAZORPAY_KEY_SECRET=...
RAZORPAY_WEBHOOK_SECRET=...
RAZORPAY_MODE=test
```

Set `RAZORPAY_KEY_ID` and `RAZORPAY_KEY_SECRET` together to enable checkout and browser verification. `RAZORPAY_WEBHOOK_SECRET` is optional for this flow; without it, Razorpay webhook events are rejected and automated event recovery/refund updates are unavailable. Add the secret from the Razorpay dashboard when you configure a public webhook. `RAZORPAY_MODE` accepts `test` or `live`; the key ID prefix must match. For production use live credentials, change mode to `live`, and provision a new webhook secret from the Razorpay dashboard. The API secret and webhook secret are different values. Customer profile notification lookup uses `PAYMENT_SYNC_KEY` as the HMAC key shared by payment and notification services.

Set `CUSTOMER_PROFILE_LOOKUP_KEY` to a separate random value of at least 32 characters in both Notification Service and Customer Profile Service. If omitted, the existing payment sync key remains a backwards-compatible fallback.

## API

All paths are under `/api/v1/payments` at Payment Service or `/payment-service/api/v1/payments` through the API Gateway.

| Method and path | Auth | Purpose |
| --- | --- | --- |
| `GET /capabilities` | Public | Reports `processingEnabled`, `webhooksEnabled`, provider, mode, and disabled reason; never returns secrets. |
| `POST /` | Customer JWT | Body `{ "orderId": "<internal UUID>" }`; loads customer-owned payment and creates/reuses Razorpay order using stored order amount. Returns `paymentId`, `orderId`, `keyId`, `razorpayOrderId`, `amount`, `currency`, `receipt`. |
| `GET /order/{orderId}/checkout` | Owner JWT | Returns checkout info for an already initiated Razorpay order. |
| `POST /order/{orderId}/verify` | Owner JWT | Body `{ "razorpayOrderId": "...", "razorpayPaymentId": "...", "razorpaySignature": "..." }`; verifies checkout signature and fetches provider state. |
| `GET /{paymentId}`, `/order/{orderId}`, `/{paymentId}/status`, `/{paymentId}/transactions` | Owner or admin | Read payment details and history. |
| `POST /{paymentId}/refund` | Admin JWT | Optional body `{ "amount": 12.50, "reason": "..." }`; omitted amount requests the remaining full balance. |
| `GET /{paymentId}/refunds` | Owner or admin | Returns provider refund IDs, amounts, reasons, statuses, and timestamps. |
| `POST /webhooks/razorpay` | No JWT; Razorpay HMAC required | Raw-body webhook receiver using `X-Razorpay-Signature`. |

Failures use existing JSON error handling: 400 malformed/invalid fields, 401 unauthenticated, 403 wrong owner, 404 missing payment, 409 invalid state or provider mismatch. Never treat the browser callback itself as proof of payment.

## Checkout and verification

1. Create an order through the existing Order Service flow. Wait for its durable `ORDER_CREATED` event to materialize the payment row.
2. Post only `orderId` to Payment Service. It checks ownership and uses the amount and currency stored from the order event.
3. Open Razorpay Checkout in the frontend with the returned public Key ID, provider order ID, amount, and currency.
4. Post the three Razorpay callback fields to `/order/{orderId}/verify`. Payment Service uses constant-time HMAC comparison, checks the provider order binding, fetches the payment and order from Razorpay, checks order ID, amount, currency, and captured state, then commits the payment and publishes an idempotent durable event.

The current frontend still presents its existing demo UPI/card choices. It must be updated to launch the Razorpay Checkout SDK and call these endpoints before customer online payments can be completed. COD remains on the current flow.

## Webhooks and refunds

In the Razorpay dashboard configure `POST https://<public-host>/payment-service/api/v1/payments/webhooks/razorpay` (or the equivalent public gateway URL), paste exactly `RAZORPAY_WEBHOOK_SECRET`, and subscribe to `payment.authorized`, `payment.captured`, `payment.failed`, `order.paid`, `refund.created`, `refund.processed`, and `refund.failed`. The endpoint verifies the exact request body signature. A durable event ID plus payload digest rejects duplicate or altered replays; current state is retrieved from Razorpay before applying transitions. Late failures do not reverse a captured payment.

Refunds are admin-only and only allowed after capture. Refund records and provider references are persisted; duplicate pending amount/reason requests are rejected. `refund.created`, `refund.processed`, and `refund.failed` webhooks update the persisted refund state idempotently, including processed events received before the create notification. Partial refund state is tracked in `refunded_amount`; the existing public PaymentStatus enum continues to report `SUCCESS` until fully refunded. Notifications cover payment success/failure and refund initiated/completed. Payment confirmation emails use an Ahaara-branded HTML layout with the trusted order number, internal order ID, store, purchased items, item subtotal, delivery/handling/discount breakdown, paid amount, and payment reference. Notification Service obtains order details from Order Service through a timestamped HMAC-signed internal endpoint. Migration `notification-service/src/main/resources/db/migration/V6__ahaara_payment_confirmation_email.sql` installs the confirmation template; the local migration was applied to `notification-service`.

## Database and deployment

Flyway migration `V5__razorpay_payment_state.sql` adds nullable provider IDs, signature and refunded amount fields, unique provider ID constraints, and `payment_refunds`; existing rows are preserved. Existing rollout config disables Flyway, so apply the matching migration through the repository's normal schema rollout process before starting binaries built with this code. `deployment/.env.example` documents the optional keys and `Start-Release.ps1` validates all-or-none credentials and mode prefix before starting.

## Local test setup and troubleshooting

Use Razorpay test-mode keys from your account, not the account login email. Configure them only in a private `.env`; leave values blank to test safe disabled startup. Confirm `GET /api/v1/payments/capabilities` before checkout and ensure both API key values reach Payment Service. If processing is disabled, verify configuration and restart it. A 409 usually indicates no order-created payment row, a stale/failed payment, a mismatch, or an existing refund. A webhook 409 typically indicates an unconfigured or invalid webhook secret or an unbound provider payment; verify the dashboard secret exactly and make sure the request reaches Payment Service without body transformation. Check Payment Service and Notification Service health and durable outbox/inbox state. Customer payment emails require a customer profile email, ZeptoMail SMTP configuration, and the shared `PAYMENT_SYNC_KEY`.

Automated tests use mocks/fixtures only; no real keys or live transactions are part of test execution.
