package io.quarkusdroneshop.homeoffice.viewmodels;

/** 注文ボードに出す、注文の現在の段階。 */
public class OrderProgress {

    public String orderId;
    /** RECEIVED, TRANSPORT, PRODUCTION, SHIPPING, DONE, CANCELLED */
    public String stage;

    public OrderProgress() {
    }

    public OrderProgress(String orderId, String stage) {
        this.orderId = orderId;
        this.stage = stage;
    }
}
