package com.metaarch.notification.event;

import java.util.*;
import com.metaarch.notification.notification.*;
import com.metaarch.notification.recipient.CustomerEmailClient;
import com.metaarch.notification.recipient.OrderEmailSummaryClient;
import com.metaarch.notification.sender.StaffOrderEmailService;
import org.slf4j.*;
import com.metaarch.sync.EventHandler;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;

@Component
public class OrderEventConsumer implements EventHandler {
  public String kind() { return "order"; }
  public String source() { return "order-service"; }
  public void handle(JsonNode payload) { consume(EventHandler.decode(payload, OrderEvent.class)); }

  private static final Logger log = LoggerFactory.getLogger(OrderEventConsumer.class);
  private final NotificationService notificationService;
  private final StaffOrderEmailService staffEmails;
  private final CustomerEmailClient customerEmails;
  private final OrderEmailSummaryClient orderEmails;
  private final String publicSiteUrl;

  public OrderEventConsumer(NotificationService notificationService, StaffOrderEmailService staffEmails,
      CustomerEmailClient customerEmails, OrderEmailSummaryClient orderEmails,
      @Value("${app.public-site-url:${PUBLIC_SITE_URL:https://ahaara.co}}") String publicSiteUrl) {
    this.notificationService = notificationService;
    this.staffEmails = staffEmails;
    this.customerEmails = customerEmails;
    this.orderEmails = orderEmails;
    this.publicSiteUrl = normalizePublicSiteUrl(publicSiteUrl);
  }

  public void consume(OrderEvent event) {
    if (event.eventType() == OrderEventType.ORDER_CREATED) {
      if ("DEMO_COD".equalsIgnoreCase(event.paymentMethod())) {
        String recipient = customerEmails.findEmail(event.customerId());
        var summary = orderEmails.findSummary(event.orderId());
        Map<String, Object> values = values(event, summary);
        UUID confirmationEventId = UUID.nameUUIDFromBytes(("ahaara-order-confirmed:" + event.orderId())
            .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        notificationService.createHtmlFromEvent(confirmationEventId, NotificationType.ORDER_CONFIRMED,
            event.customerId(), event.orderId(), recipient, values, confirmationHtml(values, publicSiteUrl));
        log.info("Created COD customer order confirmation email. eventId={}, orderId={}", event.eventId(), event.orderId());
      }
      staffEmails.notifyStaff(event);
      return;
    }
    if (event.eventType() == OrderEventType.ORDER_CANCELLED) {
      String recipient = customerEmails.findEmail(event.customerId());
      var summary = orderEmails.findSummary(event.orderId());
      Map<String, Object> values = values(event, summary);
      notificationService.createHtmlFromEvent(event.eventId(), NotificationType.ORDER_CANCELLED,
          event.customerId(), event.orderId(), recipient, values, cancellationHtml(values));
      log.info("Created customer order cancellation email. eventId={}, orderId={}", event.eventId(), event.orderId());
      return;
    }
    if (event.eventType() == OrderEventType.ORDER_STATUS_UPDATED
        && ("CONFIRMED".equalsIgnoreCase(event.status()) || "SUCCESS".equalsIgnoreCase(event.paymentStatus()))) {
      String recipient = customerEmails.findEmail(event.customerId());
      var summary = orderEmails.findSummary(event.orderId());
      Map<String, Object> values = values(event, summary);
      UUID confirmationEventId = UUID.nameUUIDFromBytes(("ahaara-order-confirmed:" + event.orderId())
          .getBytes(java.nio.charset.StandardCharsets.UTF_8));
      notificationService.createHtmlFromEvent(confirmationEventId, NotificationType.ORDER_CONFIRMED,
          event.customerId(), event.orderId(), recipient, values, confirmationHtml(values, publicSiteUrl));
      log.info("Created customer order confirmation email. eventId={}, orderId={}", event.eventId(), event.orderId());
      return;
    }
    // Customer order email is limited to the single confirmation above.
    // Payment failures have their own event and email path.
    log.info("Ignoring non-confirmation order email event. eventType={}, eventId={}, orderId={}",
        event.eventType(), event.eventId(), event.orderId());
  }

  private Map<String, Object> values(OrderEvent event, OrderEmailSummaryClient.OrderSummary summary) {
    Map<String, Object> values = new LinkedHashMap<>();
    values.put("eventId", event.eventId());
    values.put("orderId", event.orderId());
    values.put("orderNumber", summary != null && summary.orderNumber() != null ? summary.orderNumber() : event.orderNumber());
    values.put("customerId", event.customerId());
    values.put("cartId", event.cartId());
    values.put("storeId", storeName(summary == null ? event.storeId() : summary.storeId()));
    values.put("status", event.status());
    values.put("paymentStatus", event.paymentStatus());
    boolean cod = "DEMO_COD".equalsIgnoreCase(event.paymentMethod());
    boolean paidOnline = "SUCCESS".equalsIgnoreCase(event.paymentStatus());
    values.put("paymentLabel", cod ? "Cash on Delivery" : paidOnline ? "Paid online" : "Payment pending");
    values.put("paymentDetail", cod ? "Cash will be collected when your order arrives." : paidOnline ? "Payment received" : "Payment will be confirmed separately.");
    values.put("totalAmount", event.totalAmount() == null ? "0.00" : event.totalAmount().setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
    values.put("occurredAt", event.occurredAt());
    values.put("deliveryZoneId", event.deliveryZoneId());
    values.put("locationId", event.locationId());
    values.put("itemsHtml", itemRows(summary, publicSiteUrl));
    return values;
  }

  private static String confirmationHtml(Map<String, Object> values, String publicSiteUrl) {
    String orderId = html(Objects.toString(values.get("orderId"), ""));
    String orderNumber = html(Objects.toString(values.get("orderNumber"), ""));
    String store = html(Objects.toString(values.get("storeId"), "Ahaara"));
    String total = html(Objects.toString(values.get("totalAmount"), "0.00"));
    String paymentLabel = html(Objects.toString(values.get("paymentLabel"), "Payment"));
    String paymentDetail = html(Objects.toString(values.get("paymentDetail"), "Payment status pending"));
    String orderUrl = publicSiteUrl + "/order-details/" + orderId;
    return "<!doctype html><html><body style=\"margin:0;padding:20px;background:#f2f5f3;font-family:Arial,Helvetica,sans-serif;color:#19332a\"><table role=\"presentation\" width=\"100%\" cellspacing=\"0\" cellpadding=\"0\"><tr><td align=\"center\"><table role=\"presentation\" width=\"620\" cellspacing=\"0\" cellpadding=\"0\" style=\"width:100%;max-width:620px;background:#fff;border:1px solid #e1e8e4\"><tr><td style=\"padding:22px 28px;background:#087451;color:#fff\"><div style=\"font-size:13px;font-weight:bold;letter-spacing:2px\">AHAARA</div><div style=\"font-size:24px;font-weight:bold;margin-top:10px\">Your order is confirmed</div><div style=\"font-size:14px;margin-top:6px;color:#ddf5e9\">We are preparing your order.</div></td></tr><tr><td style=\"padding:24px 28px\"><p style=\"font-size:15px;line-height:1.6;margin:0 0 20px\">Hi there,<br>Your order has been confirmed. Here are the details for your records.</p><table role=\"presentation\" width=\"100%\" cellspacing=\"0\" cellpadding=\"0\" style=\"font-size:14px;line-height:1.8\"><tr><td>Order number</td><td align=\"right\"><strong>" + orderNumber + "</strong></td></tr><tr><td>Order ID</td><td align=\"right\" style=\"word-break:break-all\">" + orderId + "</td></tr><tr><td>Store</td><td align=\"right\">" + store + "</td></tr></table><h2 style=\"font-size:16px;margin:24px 0 8px\">Items in your order</h2><table role=\"presentation\" width=\"100%\" cellspacing=\"0\" cellpadding=\"0\">" + Objects.toString(values.get("itemsHtml"), "") + "</table><table role=\"presentation\" width=\"100%\" cellspacing=\"0\" cellpadding=\"0\" style=\"margin-top:18px;font-size:14px;line-height:1.8\"><tr><td>Payment</td><td align=\"right\"><strong>" + paymentLabel + "</strong></td></tr><tr><td>Payment details</td><td align=\"right\">" + paymentDetail + "</td></tr><tr><td style=\"padding-top:8px;border-top:1px solid #dfe8e3;font-size:16px;font-weight:bold\">Order total</td><td align=\"right\" style=\"padding-top:8px;border-top:1px solid #dfe8e3;font-size:16px;font-weight:bold;color:#087451\">&#8377;" + total + " INR</td></tr></table><p style=\"margin:24px 0;font-size:14px;line-height:1.6\">We will let you know when your order is on its way.</p><a href=\"" + html(orderUrl) + "\" style=\"display:inline-block;padding:12px 20px;background:#087451;color:#fff;text-decoration:none;font-weight:bold\">View order</a><p style=\"margin:24px 0 0;font-size:14px\">Thank you,<br>Ahaara</p></td></tr><tr><td style=\"padding:14px 28px;background:#f6faf8;color:#718078;font-size:11px\">This is an automatic order confirmation from Ahaara.</td></tr></table></td></tr></table></body></html>";
  }

  private static String cancellationHtml(Map<String, Object> values) {
    String orderId = html(Objects.toString(values.get("orderId"), ""));
    String orderNumber = html(Objects.toString(values.get("orderNumber"), ""));
    String store = html(Objects.toString(values.get("storeId"), "Ahaara"));
    String total = html(Objects.toString(values.get("totalAmount"), "0.00"));
    String paymentStatus = Objects.toString(values.get("paymentStatus"), "");
    String paymentCopy = "REFUNDED".equalsIgnoreCase(paymentStatus)
        ? "Your refund has been completed and is being returned to the original payment method. Banks usually take 5–6 working days to credit the amount."
        : "SUCCESS".equalsIgnoreCase(paymentStatus)
            ? "Your refund is being returned to the original payment method. After the refund is completed, banks usually take 5–6 working days to credit the amount. We’ll email you when the refund is completed."
            : "FAILED".equalsIgnoreCase(paymentStatus)
                ? "Our records show no successful online payment was captured for this order, so no refund is due. If your bank shows a debit, contact Ahaara support with your order number."
                : "No successful online payment is recorded for this order. If you selected cash on delivery, no payment was collected. If you believe you were charged, contact Ahaara support with your order number.";
    return "<!doctype html><html><body style=\"margin:0;padding:20px;background:#f2f5f3;font-family:Arial,Helvetica,sans-serif;color:#19332a\"><table role=\"presentation\" width=\"100%\" cellspacing=\"0\" cellpadding=\"0\"><tr><td align=\"center\"><table role=\"presentation\" width=\"620\" cellspacing=\"0\" cellpadding=\"0\" style=\"width:100%;max-width:620px;background:#fff;border:1px solid #e1e8e4\"><tr><td style=\"padding:22px 28px;background:#087451;color:#fff\"><div style=\"font-size:13px;font-weight:bold;letter-spacing:2px\">AHAARA</div><div style=\"font-size:24px;font-weight:bold;margin-top:10px\">Your order has been cancelled</div></td></tr><tr><td style=\"padding:24px 28px\"><p style=\"font-size:15px;line-height:1.6;margin:0 0 20px\">Hi there,<br>Your order cancellation is confirmed. Here are the details.</p><table role=\"presentation\" width=\"100%\" cellspacing=\"0\" cellpadding=\"0\" style=\"font-size:14px;line-height:1.8\"><tr><td>Order number</td><td align=\"right\"><strong>" + orderNumber + "</strong></td></tr><tr><td>Order ID</td><td align=\"right\" style=\"word-break:break-all\">" + orderId + "</td></tr><tr><td>Store</td><td align=\"right\">" + store + "</td></tr><tr><td>Order total</td><td align=\"right\">&#8377;" + total + " INR</td></tr><tr><td>Order status</td><td align=\"right\"><strong>Cancelled</strong></td></tr></table><div style=\"margin-top:20px;padding:16px;background:#eff8f3;border:1px solid #d8ece1;border-radius:8px;font-size:14px;line-height:1.6\">" + paymentCopy + "</div><p style=\"margin:24px 0 0;font-size:14px;line-height:1.6\">If you have questions, contact Ahaara support and include your order number.<br><br>Thank you,<br>Ahaara</p></td></tr><tr><td style=\"padding:14px 28px;background:#f6faf8;color:#718078;font-size:11px\">This is an automatic order update from Ahaara.</td></tr></table></td></tr></table></body></html>";
  }

  private static String itemRows(OrderEmailSummaryClient.OrderSummary summary, String publicSiteUrl) {
    if (summary == null || summary.items() == null || summary.items().isEmpty())
      return "<tr><td style=\"padding:12px 0;color:#64746d\">Order items</td></tr>";
    return summary.items().stream().map(item -> {
      String name = html(item.productName() == null ? "Item" : item.productName());
      String price = item.totalPrice() == null ? "0.00" : item.totalPrice().setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
      String image = safeImage(item.imageUrl(), publicSiteUrl);
      String imageCell = "<td width=\"84\" style=\"padding:10px 12px 10px 0\"><img src=\"" + image + "\" width=\"68\" height=\"68\" alt=\"" + name + "\" style=\"display:block;width:68px;height:68px;object-fit:contain;border:1px solid #e5ece8;background:#fff\"></td>";
      return "<tr>" + imageCell + "<td style=\"padding:10px 0;border-bottom:1px solid #e8efeb;font-size:14px\"><strong>" + name + "</strong><br><span style=\"font-size:12px;color:#708078\">Seller: Ahaara &middot; Qty: " + item.quantity() + "</span></td><td align=\"right\" style=\"padding:10px 0 10px 8px;border-bottom:1px solid #e8efeb;white-space:nowrap;font-size:14px\">&#8377;" + price + "</td></tr>";
    }).collect(java.util.stream.Collectors.joining());
  }

  private static String storeName(String storeId) {
    if (storeId == null || storeId.isBlank()) return "Ahaara";
    return "global-store".equalsIgnoreCase(storeId) ? "Ahaara Global Store" : storeId;
  }

  private static String safeImage(String value, String publicSiteUrl) {
    String fallback = publicSiteUrl + "/product-placeholder.png";
    if (value == null || value.isBlank()) return html(fallback);
    try {
      java.net.URI image = java.net.URI.create(value.trim());
      if (!image.isAbsolute()) image = java.net.URI.create(publicSiteUrl).resolve(image);
      if (!"https".equalsIgnoreCase(image.getScheme()) || image.getHost() == null || image.getUserInfo() != null)
        return html(fallback);
      return html(image.toASCIIString());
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
}
