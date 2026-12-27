package io.quarkusdroneshop.homeoffice.viewmodels;

/** 補充の依頼の状況。state: PENDING, APPROVED, REJECTED。日時は ISO 8601。 */
public class RestockOrder {

    public String requestId;
    public String kind;
    public String itemId;
    public int quantity;
    public String note;
    public String state;
    public String requestedAt;
    public String decidedAt;

    public RestockOrder() {
    }

    public RestockOrder(String requestId, String kind, String itemId, int quantity, String note, String state,
            String requestedAt, String decidedAt) {
        this.requestId = requestId;
        this.kind = kind;
        this.itemId = itemId;
        this.quantity = quantity;
        this.note = note;
        this.state = state;
        this.requestedAt = requestedAt;
        this.decidedAt = decidedAt;
    }
}
