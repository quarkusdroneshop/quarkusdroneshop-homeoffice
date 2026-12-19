package io.quarkusdroneshop.homeoffice.viewmodels;

/**
 * dataproduct-customer-360 (customerName ごとの現在プロファイル) の表示用モデル。
 * 個人情報を含むため、画面向けには {@link #masked()} で氏名・会員IDを伏せて返す。
 */
public class Customer360 {

    /** 氏名のハッシュ (画面から履歴を引くための不透明キー。マスク後も変わらない)。 */
    public String customerId;
    public String customerName;
    public String loyaltyMemberId;
    public String lastLocation;
    public String lastOrderId;
    public long lastOrderAt;
    public long totalOrders;
    public long updatedAt;

    public Customer360() {
    }

    public Customer360(String customerName, String loyaltyMemberId, String lastLocation, String lastOrderId,
            long lastOrderAt, long totalOrders, long updatedAt) {
        this.customerName = customerName;
        this.customerId = idOf(customerName);
        this.loyaltyMemberId = loyaltyMemberId;
        this.lastLocation = lastLocation;
        this.lastOrderId = lastOrderId;
        this.lastOrderAt = lastOrderAt;
        this.totalOrders = totalOrders;
        this.updatedAt = updatedAt;
    }

    /** 氏名は先頭 1 文字のみ、会員ID は先頭 2 文字のみ残して伏せる (Customer 360 の README のマスキング方針)。 */
    public Customer360 masked() {
        Customer360 m = new Customer360(mask(customerName, 1), mask(loyaltyMemberId, 2), lastLocation, lastOrderId,
                lastOrderAt, totalOrders, updatedAt);
        m.customerId = this.customerId;   // マスク前の氏名から作った ID を保つ
        return m;
    }

    public static String idOf(String name) {
        try {
            byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest((name == null ? "" : name)
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                sb.append(String.format("%02x", h[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static String mask(String value, int keep) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        int n = value.codePointCount(0, value.length());
        if (n <= keep) {
            return "*".repeat(n);
        }
        int end = value.offsetByCodePoints(0, keep);
        return value.substring(0, end) + "*".repeat(Math.min(n - keep, 6));
    }
}
