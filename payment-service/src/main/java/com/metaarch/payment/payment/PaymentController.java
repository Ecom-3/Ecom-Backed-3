package com.metaarch.payment.payment;

import java.net.URI;
import java.util.*;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/payments")
public class PaymentController {
  private final PaymentService service;
  private final com.metaarch.payment.provider.RazorpayProperties razorpay;
  private final boolean razorpayProviderPresent;
  public PaymentController(PaymentService service) { this(service, new com.metaarch.payment.provider.RazorpayProperties("", "", "", "test"), false); }
  @org.springframework.beans.factory.annotation.Autowired
  public PaymentController(PaymentService service, com.metaarch.payment.provider.RazorpayProperties razorpay,
                           org.springframework.beans.factory.ObjectProvider<com.metaarch.payment.provider.RazorpayPaymentProvider> provider) {
    this(service, razorpay, provider.getIfAvailable() != null);
  }
  private PaymentController(PaymentService service, com.metaarch.payment.provider.RazorpayProperties razorpay, boolean providerPresent) {
    this.service = service; this.razorpay = razorpay; this.razorpayProviderPresent = providerPresent;
  }
  @GetMapping("/capabilities") public Map<String, Object> capabilities() {
    return Map.of("processingEnabled", razorpayProviderPresent && razorpay.configured(), "provider", razorpayProviderPresent ? "RAZORPAY" : "NONE",
      "webhooksEnabled", razorpayProviderPresent && razorpay.webhookConfigured(), "mode", razorpay.mode(),
      "reason", razorpay.configured() ? "Razorpay checkout and verification are available." : "Payments are unavailable until Razorpay API credentials are configured.");
  }

  @org.springframework.security.access.prepost.PreAuthorize("@paymentAccess.administrator()")
  @GetMapping("/admin") public List<PaymentResponse> listForAdministrators() { return service.listForAdministrators(); }

  @org.springframework.security.access.prepost.PreAuthorize("@paymentAccess.administrator()")
  @PostMapping("/admin") public ResponseEntity<PaymentResponse> recordPending(@Valid @RequestBody ManualPendingPaymentRequest request) {
    PaymentResponse payment=service.recordPendingPayment(request);
    return ResponseEntity.created(URI.create("/api/v1/payments/"+payment.id())).body(payment);
  }

  @org.springframework.security.access.prepost.PreAuthorize("isAuthenticated()")
  @PostMapping public RazorpayCheckoutResponse initiate(@Valid @RequestBody InitiatePaymentRequest request) { return service.initiateCheckout(request.orderId()); }
  @org.springframework.security.access.prepost.PreAuthorize("isAuthenticated()")
  @PostMapping("/order/{orderId}/cancel-checkout") public PaymentResponse cancelCheckout(@PathVariable UUID orderId) { return service.cancelCheckout(orderId); }
  @org.springframework.security.access.prepost.PreAuthorize("isAuthenticated()")
  @GetMapping("/order/{orderId}/checkout") public RazorpayCheckoutResponse checkout(@PathVariable UUID orderId) { return service.checkout(orderId); }
  @org.springframework.security.access.prepost.PreAuthorize("isAuthenticated()")
  @PostMapping("/order/{orderId}/verify") public PaymentResponse verify(@PathVariable UUID orderId, @Valid @RequestBody VerifyRazorpayPaymentRequest request) { return service.verifyRazorpay(orderId, request); }
  @org.springframework.security.access.prepost.PreAuthorize("@paymentAccess.owner(#paymentId)")
  @GetMapping("/{paymentId}") public PaymentResponse get(@PathVariable UUID paymentId) { return service.get(paymentId); }
  @org.springframework.security.access.prepost.PreAuthorize("@paymentAccess.order(#orderId)")
  @GetMapping("/order/{orderId}") public PaymentResponse getByOrder(@PathVariable UUID orderId) { return service.getByOrder(orderId); }
  @org.springframework.security.access.prepost.PreAuthorize("false")
  @PostMapping("/{paymentId}/process-demo") public PaymentResponse processDemoPayment(@PathVariable UUID paymentId, @Valid @RequestBody ProcessDemoPaymentRequest request) { return service.processDemoPayment(paymentId, request); }
  @org.springframework.security.access.prepost.PreAuthorize("@paymentAccess.owner(#paymentId)")
  @GetMapping("/{paymentId}/status") public PaymentStatusResponse status(@PathVariable UUID paymentId) { return service.status(paymentId); }
  @org.springframework.security.access.prepost.PreAuthorize("@paymentAccess.administrator()")
  @PostMapping("/{paymentId}/refund") public PaymentResponse refund(@PathVariable UUID paymentId, @Valid @RequestBody(required = false) RazorpayRefundRequest request) { return service.refundRazorpay(paymentId, request); }
  @org.springframework.security.access.prepost.PreAuthorize("@paymentAccess.owner(#paymentId)")
  @GetMapping("/{paymentId}/refunds") public List<PaymentRefundResponse> refunds(@PathVariable UUID paymentId) { return service.refunds(paymentId); }
  @org.springframework.security.access.prepost.PreAuthorize("@paymentAccess.owner(#paymentId)")
  @GetMapping("/{paymentId}/transactions") public List<PaymentTransactionResponse> transactions(@PathVariable UUID paymentId) { return service.getTransactions(paymentId); }
}
