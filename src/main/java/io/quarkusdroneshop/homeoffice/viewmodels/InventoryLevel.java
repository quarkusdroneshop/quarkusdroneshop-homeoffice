package io.quarkusdroneshop.homeoffice.viewmodels;

/** 機体の現在庫。 */
public class InventoryLevel {

    public String item;

    public int inStockQuantity;

    public InventoryLevel() {
    }

    public InventoryLevel(String item, int inStockQuantity) {
        this.item = item;
        this.inStockQuantity = inStockQuantity;
    }
}
