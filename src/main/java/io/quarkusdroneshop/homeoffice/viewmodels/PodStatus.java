package io.quarkusdroneshop.homeoffice.viewmodels;

/** 1 つのサービスの Pod の状態 */
public class PodStatus {
    public String name;
    /** OK / NG / UNKNOWN */
    public String status;
    public int readyPods;
    public int totalPods;
    public int restarts;
    /** いちばん新しく起動した Pod の起動時刻 (ISO 8601) */
    public String startedAt;
    /** CPU 使用量 (ミリコア)。取れないときは null */
    public Double cpuMillicores;
    /** メモリ使用量 (バイト)。取れないときは null */
    public Double memoryBytes;
    public String detail;

    public PodStatus() {}

    public PodStatus(String name, String status, String detail) {
        this.name = name;
        this.status = status;
        this.detail = detail;
    }
}
