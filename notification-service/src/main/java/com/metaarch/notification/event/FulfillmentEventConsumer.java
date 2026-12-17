package com.metaarch.notification.event;

import java.util.*;
import org.slf4j.*;
import com.metaarch.sync.EventHandler;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

@Component
public class FulfillmentEventConsumer implements EventHandler {
  public String kind() { return "fulfillment"; }
  public String source() { return "fulfillment-service"; }
  public void handle(JsonNode payload) { consume(EventHandler.decode(payload, FulfillmentEvent.class)); }

  private static final Logger log = LoggerFactory.getLogger(FulfillmentEventConsumer.class);
  public void consume(FulfillmentEvent event) {
    log.info("Ignoring fulfillment email event; order confirmation is the only customer order email. eventType={}, eventId={}, orderId={}",
        event.eventType(), event.eventId(), event.orderId());
  }
}
