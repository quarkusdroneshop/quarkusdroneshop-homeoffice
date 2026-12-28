package io.quarkusdroneshop.homeoffice.viewmodels;

import io.quarkus.runtime.annotations.RegisterForReflection;

@RegisterForReflection
public class FailedOrder {

    public String orderId;
    public String name;
    public String item;
    public String failureReason;
    public String failedAt;
    public int retryCount;
    /** 分析の結果: COMPLETED (製造済み) / INCOMPLETE (完了の記録がない) / UNKNOWN (判断できない) */
    public String verdict;
    /** FAILED (対応待ち) / RETRIED (再投入を依頼中) */
    public String status;
    /** 直前の操作の結果 */
    public String note;

    public FailedOrder() {}

    public FailedOrder(String orderId, String name, String item,
                       String failureReason, String failedAt, int retryCount) {
        this.orderId       = orderId;
        this.name          = name;
        this.item          = item;
        this.failureReason = failureReason;
        this.failedAt      = failedAt;
        this.retryCount    = retryCount;
    }

    public String getVerdict() {
        return verdict;
    }
    public String getStatus() {
        return status;
    }
    public String getNote() {
        return note;
    }
    public String getOrderId()       {
        return orderId;
    }
    public String getName()          {
        return name;
    }
    public String getItem()          {
        return item;
    }
    public String getFailureReason() {
        return failureReason;
    }
    public String getFailedAt()      {
        return failedAt;
    }
    public int    getRetryCount()    {
        return retryCount;
    }
}
