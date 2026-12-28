package io.quarkusdroneshop.homeoffice.viewmodels;

/** 注文ボードに出す、注文の現在の段階。 */
public class OrderProgress {

    public String orderId;
    /** RECEIVED, TRANSPORT, PRODUCTION, SHIPPING, DONE, CANCELLED */
    public String stage;
    /** 完了またはキャンセルになった時刻 (ISO-8601)。進行中は null。 */
    public String finishedAt;

    public OrderProgress() {
    }

    public OrderProgress(String orderId, String stage, String finishedAt) {
        this.finishedAt = finishedAt;
        this.orderId = orderId;
        this.stage = stage;
    }
}
