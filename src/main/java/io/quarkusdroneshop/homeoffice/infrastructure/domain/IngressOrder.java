package io.quarkusdroneshop.homeoffice.infrastructure.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.quarkusdroneshop.homeoffice.domain.OrderSource;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public class IngressOrder {

    private final String orderId;
    private final OrderSource orderSource;
    private final String location;
    private final String loyaltyMemberId;
    private final Instant timestamp;
    private final EventType eventType;
    private final List<IngressLineItem> qdca10LineItems;
    private final List<IngressLineItem> qdca10proLineItems;

    @JsonCreator(mode = JsonCreator.Mode.PROPERTIES)
    public IngressOrder(
            @JsonProperty("id") String orderId,
            @JsonProperty("orderSource") OrderSource orderSource,
            @JsonProperty("location") String location,
            @JsonProperty("loyaltyMemberId") String loyaltyMemberId,
            @JsonProperty("timestamp") Instant timestamp,
            @JsonProperty("eventType") EventType eventType,
            @JsonProperty("qdca10LineItems") List<IngressLineItem> qdca10LineItems,
            @JsonProperty("qdca10proLineItems") List<IngressLineItem> qdca10proLineItems) {
        this.orderId = orderId;
        this.orderSource = orderSource;
        this.location = location;
        this.loyaltyMemberId = loyaltyMemberId;
        this.timestamp = timestamp;
        this.eventType = eventType;
        this.qdca10LineItems = qdca10LineItems;
        this.qdca10proLineItems = qdca10proLineItems;
    }

    public String getOrderId() {
        return orderId;
    }

    public OrderSource getOrderSource() {
        return orderSource;
    }

    public String getLocation() {
        return location;
    }

    public Optional<String> getLoyaltyMemberId() {
        return Optional.ofNullable(loyaltyMemberId);
    }

    public Optional<Instant> getTimestamp() {
        return Optional.ofNullable(timestamp);
    }

    public Optional<EventType> getEventType() {
        return Optional.ofNullable(eventType);
    }

    public Optional<List<IngressLineItem>> getQdca10LineItems() {
        return Optional.ofNullable(qdca10LineItems);
    }

    public Optional<List<IngressLineItem>> getQdca10proLineItems() {
        return Optional.ofNullable(qdca10proLineItems);
    }
}
