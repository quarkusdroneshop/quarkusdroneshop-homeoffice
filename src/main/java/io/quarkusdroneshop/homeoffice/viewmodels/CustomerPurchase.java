package io.quarkusdroneshop.homeoffice.viewmodels;

import java.util.List;

/** 顧客の購入履歴 1 件 (customer-360 の更新履歴 + 注文DBの明細)。 */
public class CustomerPurchase {
    public String orderId;
    public long orderedAt;
    public String location;
    public long orderCount;      // この注文時点の累計注文数
    public List<String> items;   // 注文DBにあれば品目
    public Double total;         // 注文DBにあれば合計金額

    public CustomerPurchase() {}

    public CustomerPurchase(String orderId, long orderedAt, String location, long orderCount) {
        this.orderId = orderId;
        this.orderedAt = orderedAt;
        this.location = location;
        this.orderCount = orderCount;
    }
}
