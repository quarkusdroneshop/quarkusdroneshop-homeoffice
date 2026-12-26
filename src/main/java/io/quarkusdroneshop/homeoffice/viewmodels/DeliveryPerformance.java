package io.quarkusdroneshop.homeoffice.viewmodels;

/** 明細ごとの納期の遵守 (dataproduct-delivery-performance)。時刻はエポックミリ秒。delaySeconds が 0 以下なら遵守。 */
public class DeliveryPerformance {

    public String lineItemId;
    public String orderId;
    public String item;
    public String deliveryOption;
    public long promisedDueAt;
    public long completedAt;
    public long delaySeconds;
    /** "工程=秒" をカンマで並べた文字列。 */
    public String processSeconds;
    public long attempts;
    public boolean simulated;

    public DeliveryPerformance() {
    }

    public DeliveryPerformance(String lineItemId, String orderId, String item, String deliveryOption,
            long promisedDueAt, long completedAt, long delaySeconds, String processSeconds, long attempts,
            boolean simulated) {
        this.lineItemId = lineItemId;
        this.orderId = orderId;
        this.item = item;
        this.deliveryOption = deliveryOption;
        this.promisedDueAt = promisedDueAt;
        this.completedAt = completedAt;
        this.delaySeconds = delaySeconds;
        this.processSeconds = processSeconds;
        this.attempts = attempts;
        this.simulated = simulated;
    }
}
