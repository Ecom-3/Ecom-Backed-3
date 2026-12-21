package com.metaarch.notification.event;

import java.util.*;
import com.metaarch.notification.notification.*;
import com.metaarch.notification.recipient.CustomerEmailClient;
import com.metaarch.notification.recipient.OrderEmailSummaryClient;
import org.slf4j.*;
import com.metaarch.sync.EventHandler;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;

@Component
public class PaymentEventConsumer implements EventHandler {
  public String kind() { return "payment"; }
  public String source() { return "payment-service"; }
  public void handle(JsonNode payload) { consume(EventHandler.decode(payload, PaymentEvent.class)); }

  private static final Logger log = LoggerFactory.getLogger(PaymentEventConsumer.class);
  private final NotificationService notificationService;
  private final CustomerEmailClient customerEmails;
  private final OrderEmailSummaryClient orderEmails;
  private final String publicSiteUrl;

  public PaymentEventConsumer(NotificationService notificationService, CustomerEmailClient customerEmails,
      OrderEmailSummaryClient orderEmails,
      @Value("${app.public-site-url:${PUBLIC_SITE_URL:https://ahaara.co}}") String publicSiteUrl) {
    this.notificationService = notificationService;
    this.customerEmails = customerEmails;
    this.orderEmails = orderEmails;
    this.publicSiteUrl = normalizePublicSiteUrl(publicSiteUrl);
  }

  public void consume(PaymentEvent event) {
    if (event.eventType() == PaymentEventType.PAYMENT_SUCCESS) {
      log.info("Skipping payment-success email; the order confirmation email covers this order. orderId={}", event.orderId());
      return;
    }
    if (event.eventType() != PaymentEventType.PAYMENT_FAILED
        && event.eventType() != PaymentEventType.PAYMENT_REFUND_COMPLETED) {
      log.info("Ignoring unsupported payment event. eventType={}, eventId={}, paymentId={}", event.eventType(), event.eventId(), event.paymentId());
      return;
    }
    log.info("Creating notification from payment event. eventType={}, eventId={}, paymentId={}", event.eventType(), event.eventId(), event.paymentId());
    String recipient = customerEmails.findEmail(event.customerId());
    var summary = orderEmails.findSummary(event.orderId());
    Map<String, Object> templateValues = values(event, summary);
    if (event.eventType() == PaymentEventType.PAYMENT_FAILED) {
      notificationService.createPaymentFailureFromEvent(event.eventId(), event.customerId(), event.orderId(), recipient, templateValues);
    } else {
      notificationService.createFromEvent(event.eventId(), NotificationType.PAYMENT_REFUND_COMPLETED,
          NotificationChannel.EMAIL, event.customerId(), event.orderId(), recipient, templateValues);
    }
  }

  private Map<String, Object> values(PaymentEvent event, OrderEmailSummaryClient.OrderSummary summary) {
    Map<String, Object> values = new LinkedHashMap<>();
    values.put("eventId", event.eventId());
    values.put("paymentId", event.paymentId());
    values.put("orderId", event.orderId());
    values.put("customerId", event.customerId());
    values.put("paymentReference", event.paymentReference());
    values.put("amount", amount(event.amount()));
    values.put("refundAmount", amount(event.refundAmount()));
    values.put("currency", event.currency());
    values.put("status", event.status());
    values.put("occurredAt", event.occurredAt());
    values.put("orderNumber", summary == null || summary.orderNumber() == null ? event.orderId() : summary.orderNumber());
    values.put("storeId", summary == null ? "Ahaara" : storeName(summary.storeId()));
    values.put("orderUrl", publicSiteUrl + "/order-details/" + event.orderId());
    values.put("deliveryCharge", amount(summary == null ? null : summary.deliveryCharge()));
    values.put("handlingFee", amount(summary == null ? null : summary.handlingFee()));
    values.put("discountAmount", amount(summary == null ? null : summary.discountAmount()));
    values.put("itemsSubtotal", amount(summary == null || summary.items() == null ? null : summary.items().stream()
        .map(item -> item.totalPrice() == null ? java.math.BigDecimal.ZERO : item.totalPrice())
        .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add)));
    values.put("itemsText", itemLines(summary));
    values.put("itemsHtml", itemLinesHtml(summary));
    return values;
  }

  private static String storeName(String storeId) {
    if (storeId == null || storeId.isBlank()) return "Ahaara";
    if ("global-store".equalsIgnoreCase(storeId)) return "Ahaara Global Store";
    return storeId;
  }

  private static String amount(java.math.BigDecimal value) {
    return value == null ? "0.00" : value.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
  }

  private static String itemLines(OrderEmailSummaryClient.OrderSummary summary) {
    if (summary == null || summary.items() == null || summary.items().isEmpty()) return "Order items are being prepared.";
    return summary.items().stream().filter(Objects::nonNull).map(item -> String.format(Locale.ROOT, "- %s x %d - INR %s",
        item.productName() == null ? "Item" : item.productName(), item.quantity(), amount(item.totalPrice())))
        .collect(java.util.stream.Collectors.joining("\n"));
  }

  private String itemLinesHtml(OrderEmailSummaryClient.OrderSummary summary) {
    if (summary == null || summary.items() == null || summary.items().isEmpty()) return "<p style=\"margin:0;color:#64746d\">Order items are being prepared.</p>";
    return summary.items().stream().filter(Objects::nonNull).map(item -> {
      String name = html(item.productName() == null ? "Item" : item.productName());
      String image = safeImage(item.imageUrl(), publicSiteUrl);
      String imageCell = "<td width=\"92\" valign=\"middle\" style=\"padding:12px 14px 12px 0\"><img src=\"" + image + "\" width=\"76\" height=\"76\" alt=\"" + name + "\" style=\"display:block;width:76px;height:76px;object-fit:contain;border:1px solid #e5ece8;border-radius:8px;background:#fff\"></td>";
      return "<tr>" + imageCell + "<td valign=\"middle\" style=\"padding:12px 0;border-bottom:1px solid #e8efeb;font:14px Arial,sans-serif;color:#243b32\"><strong>" + name + "</strong><br><span style=\"color:#708078;font-size:12px\">Seller: Ahaara &middot; Qty: " + item.quantity() + "</span></td><td align=\"right\" valign=\"middle\" style=\"padding:12px 0 12px 10px;border-bottom:1px solid #e8efeb;font:14px Arial,sans-serif;color:#19332a;white-space:nowrap\">&#8377;" + amount(item.totalPrice()) + "</td></tr>";
    }).collect(java.util.stream.Collectors.joining());
  }

  private static String safeImage(String value, String publicSiteUrl) {
    String fallback = publicSiteUrl + "/product-placeholder.png";
    if (value == null || value.isBlank()) return html(fallback);
    try {
      java.net.URI uri = java.net.URI.create(value.trim());
      if (!uri.isAbsolute()) uri = java.net.URI.create(publicSiteUrl).resolve(uri);
      if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) return html(fallback);
      return html(uri.toASCIIString());
    } catch (IllegalArgumentException ex) {
      return html(fallback);
    }
  }

  private static String normalizePublicSiteUrl(String value) {
    if (value == null || value.isBlank()) return "https://ahaara.co";
    try {
      java.net.URI uri = java.net.URI.create(value.trim());
      if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
          || uri.getQuery() != null || uri.getFragment() != null) return "https://ahaara.co";
      String normalized = uri.toASCIIString();
      while (normalized.endsWith("/")) normalized = normalized.substring(0, normalized.length() - 1);
      return normalized;
    } catch (IllegalArgumentException ex) {
      return "https://ahaara.co";
    }
  }

  private static String html(String value) {
    return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&#39;");
  }

  private static String paymentConfirmationHtml(Map<String, Object> values) {
    return "<!doctype html><html><body style=\"margin:0;padding:20px;background:#f2f5f3;font-family:Arial,Helvetica,sans-serif;color:#172b24\"><table role=\"presentation\" width=\"100%\" cellspacing=\"0\" cellpadding=\"0\"><tr><td align=\"center\"><table role=\"presentation\" width=\"620\" cellspacing=\"0\" cellpadding=\"0\" style=\"width:100%;max-width:620px;background:#fff;border:1px solid #e1e8e4\"><tr><td style=\"padding:22px 28px;background:#087451;color:#fff\"><div style=\"font-size:13px;font-weight:bold;letter-spacing:2px\">AHAARA</div><div style=\"font-size:23px;font-weight:bold;margin-top:10px\">Payment confirmed</div><div style=\"font-size:14px;margin-top:6px;color:#ddf5e9\">Your order is being prepared.</div></td></tr><tr><td style=\"padding:24px 28px\"><p style=\"font-size:15px;line-height:1.6;margin:0 0 20px\">Hi there,<br>Thank you for shopping with Ahaara. Your payment was received and your order is confirmed.</p><h2 style=\"font-size:16px;margin:0 0 12px\">Order details</h2><table role=\"presentation\" width=\"100%\" cellspacing=\"0\" cellpadding=\"0\" style=\"font-size:13px;line-height:1.7;color:#34463f\"><tr><td style=\"padding:3px 0\">Order number</td><td align=\"right\"><strong>" + html(Objects.toString(values.get("orderNumber"), "")) + "</strong></td></tr><tr><td style=\"padding:3px 0\">Order ID</td><td align=\"right\" style=\"word-break:break-all\">" + html(Objects.toString(values.get("orderId"), "")) + "</td></tr><tr><td style=\"padding:3px 0\">Store</td><td align=\"right\">" + html(Objects.toString(values.get("storeId"), "Ahaara")) + "</td></tr></table><h2 style=\"font-size:16px;margin:24px 0 8px\">Items in your order</h2><table role=\"presentation\" width=\"100%\" cellspacing=\"0\" cellpadding=\"0\">" + Objects.toString(values.get("itemsHtml"), "") + "</table><h2 style=\"font-size:16px;margin:22px 0 8px\">Payment summary</h2><table role=\"presentation\" width=\"100%\" cellspacing=\"0\" cellpadding=\"0\" style=\"font-size:13px;line-height:1.8;color:#34463f\"><tr><td>Items subtotal</td><td align=\"right\">&#8377;" + html(Objects.toString(values.get("itemsSubtotal"), "0.00")) + "</td></tr><tr><td>Delivery</td><td align=\"right\">&#8377;" + html(Objects.toString(values.get("deliveryCharge"), "0.00")) + "</td></tr><tr><td>Handling</td><td align=\"right\">&#8377;" + html(Objects.toString(values.get("handlingFee"), "0.00")) + "</td></tr><tr><td>Discount</td><td align=\"right\">− &#8377;" + html(Objects.toString(values.get("discountAmount"), "0.00")) + "</td></tr><tr><td style=\"padding-top:10px;border-top:1px solid #dfe8e3;font-size:16px;font-weight:bold\">Paid</td><td align=\"right\" style=\"padding-top:10px;border-top:1px solid #dfe8e3;font-size:16px;font-weight:bold;color:#087451\">&#8377;" + html(Objects.toString(values.get("amount"), "0.00")) + " INR</td></tr></table><p style=\"margin:16px 0 0;font-size:12px;color:#64746d\">Payment reference: " + html(Objects.toString(values.get("paymentReference"), "")) + "</p><p style=\"margin:24px 0 0;font-size:14px;line-height:1.6\">We will let you know when your order is on its way.<br><br>Thank you,<br>Ahaara</p></td></tr><tr><td style=\"padding:14px 28px;background:#f6faf8;color:#718078;font-size:11px\">This is an automatic confirmation from Ahaara. Keep this email for your order reference.</td></tr></table></td></tr></table></body></html>";
  }
}
