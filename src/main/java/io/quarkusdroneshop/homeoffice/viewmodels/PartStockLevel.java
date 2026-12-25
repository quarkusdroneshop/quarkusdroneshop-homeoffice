package io.quarkusdroneshop.homeoffice.viewmodels;

import io.quarkus.runtime.annotations.RegisterForReflection;

/** inventory サービスの /inventory/parts から取得した、オプション部品の在庫。 */
@RegisterForReflection
public class PartStockLevel {

    public String partId;

    public int quantity;

    public int restockSeconds;

    public PartStockLevel() {
    }

    public PartStockLevel(String partId, int quantity, int restockSeconds) {
        this.partId = partId;
        this.quantity = quantity;
        this.restockSeconds = restockSeconds;
    }
}
