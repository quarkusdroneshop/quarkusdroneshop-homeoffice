package io.quarkusdroneshop.homeoffice.infrastructure;

import com.sun.net.httpserver.HttpServer;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkusdroneshop.homeoffice.domain.Item;
import io.quarkusdroneshop.homeoffice.domain.LineItem;
import io.quarkusdroneshop.homeoffice.domain.Order;
import io.quarkusdroneshop.homeoffice.domain.OrderSource;
import io.quarkusdroneshop.homeoffice.viewmodels.AppSettingsInput;
import io.quarkusdroneshop.homeoffice.viewmodels.AppSettingsResult;
import io.quarkusdroneshop.homeoffice.viewmodels.AssemblyLeadTime;
import io.quarkusdroneshop.homeoffice.viewmodels.Customer360;
import io.quarkusdroneshop.homeoffice.viewmodels.CustomerPurchase;
import io.quarkusdroneshop.homeoffice.viewmodels.InventoryTurnover;
import io.quarkusdroneshop.homeoffice.viewmodels.LiveOrder;
import io.quarkusdroneshop.homeoffice.viewmodels.ProductSales;
import io.quarkusdroneshop.homeoffice.viewmodels.SalesTrend;
import io.quarkusdroneshop.homeoffice.viewmodels.ServiceHealth;
import io.quarkusdroneshop.homeoffice.viewmodels.ServiceHealthInput;
import io.quarkusdroneshop.homeoffice.viewmodels.ServiceMetricsResult;
import io.quarkusdroneshop.homeoffice.viewmodels.StockoutRisk;
import io.quarkusdroneshop.homeoffice.infrastructure.domain.ItemSales;
import io.quarkusdroneshop.homeoffice.infrastructure.domain.StoreServerSales;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** OrdersResource (GraphQL の入口) の、各クエリ・ミューテーションを直接呼ぶ。DB は H2、HTTP はテスト内のローカルサーバー。 */
@QuarkusTest
class OrdersResourceCoverageTest {

    private static HttpServer server;
    private static String base;

    @Inject
    OrdersResource resource;

    @Inject
    AnalyticsService analytics;

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/up", ex -> reply(ex, 200, "{\"status\":\"UP\"}"));
        server.createContext("/down", ex -> reply(ex, 200, "{\"status\":\"DOWN\"}"));
        server.createContext("/err", ex -> reply(ex, 500, "boom"));
        server.createContext("/metrics", ex -> reply(ex, 200, String.join("\n",
                "# HELP system_cpu_usage cpu",
                "system_cpu_usage 0.25",
                "jvm_memory_used_bytes{area=\"heap\",id=\"G1\"} 1000",
                "jvm_memory_used_bytes{area=\"nonheap\",id=\"Meta\"} 300",
                "jvm_memory_max_bytes{area=\"heap\",id=\"G1\"} 4000",
                "jvm_memory_max_bytes{area=\"heap\",id=\"Eden\"} -1",
                "jvm_threads_live_threads 42",
                "process_uptime_seconds 12.5",
                "system_cpu_usage notanumber")));
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterAll
    static void stopServer() {
        server.stop(0);
    }

    private static void reply(com.sun.net.httpserver.HttpExchange ex, int code, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(code, b.length);
        ex.getResponseBody().write(b);
        ex.close();
    }

    private static ServiceHealthInput input(String name, String url) {
        ServiceHealthInput i = new ServiceHealthInput();
        i.setName(name);
        i.setUrl(url);
        return i;
    }

    @Transactional
    Order persistOrder(String location, Item item, String preparedBy, Instant placed, Instant completed,
                       String loyalty) {
        List<LineItem> items = new ArrayList<>();
        LineItem lineItem = new LineItem(item, item.getPrice(), preparedBy);
        lineItem.id = UUID.randomUUID();
        items.add(lineItem);
        Order o = new Order(UUID.randomUUID().toString(), items, OrderSource.WEB, location, "ext-1", loyalty,
                placed, completed);
        o.persist();
        return o;
    }

    @Test
    void ordersByLocationAndItemSales() {
        persistOrder("TOKYO", Item.QDC_A101, "kei", Instant.now(), null, null);
        assertFalse(resource.ordersForLocation("TOKYO").isEmpty());
        assertTrue(resource.ordersForLocation("NOWHERE").isEmpty());
        assertFalse(resource.getOrdersByLocation().isEmpty());
        List<ItemSales> sales = resource.getItemSales();
        assertEquals(Item.values().length, sales.size());
    }

    @Test
    void storeServerSalesAggregatesByServer() {
        persistOrder("TOKYO", Item.QDC_A101, "alice", Instant.now(), null, null);
        persistOrder("TOKYO", Item.QDC_A101, "alice", Instant.now(), null, null);
        persistOrder("TOKYO", Item.QDC_A102, "alice", Instant.now(), null, null);
        persistOrder("TOKYO", Item.QDC_A101, "bob", Instant.now(), null, null);
        List<StoreServerSales> list = resource.getStoreServerSales();
        assertTrue(list.stream().anyMatch(s -> "alice".equals(s.server)));
        assertTrue(list.stream().anyMatch(s -> "bob".equals(s.server)));
    }

    @Test
    void productSalesByDate() {
        persistOrder("TOKYO", Item.QDC_A101, "kei", Instant.now(), null, null);
        String today = LocalDate.now(ZoneId.of("UTC")).toString();
        List<ProductSales> first = resource.getProductSalesByDate(today, today);
        assertNotNull(first);
        // 2 回目は、既存の ProductSales / ProductItemSales を更新する経路を通る
        assertNotNull(resource.getProductSalesByDate(today, today));
    }

    @Test
    void datesBetween() {
        Instant s = Instant.parse("2026-01-01T00:00:00Z");
        assertEquals(3, OrdersResource.getDatesBetween(s, s.plus(3, ChronoUnit.DAYS)).size());
        assertTrue(OrdersResource.getDatesBetween(s, s).isEmpty());
    }

    @Test
    void trendsAndTotalsByDate() {
        long day = Instant.parse("2026-03-10T00:00:00Z").toEpochMilli();
        analytics.addSalesTrendDaily(new SalesTrend("QDC_A101", day, day + 86_400_000L, 3, 300.0, "QDCA10", "TOKYO"));
        analytics.addSalesTrendDaily(new SalesTrend("QDC_A101", day, day + 86_400_000L, 2, 200.0, "QDCA10", "TOKYO"));
        analytics.addSalesTrendDaily(new SalesTrend("NOT_AN_ITEM", day, day + 1, 1, 1.0, "QDCA10", "TOKYO"));
        analytics.addSalesTrendDaily(new SalesTrend("QDC_A102", day, day + 1, 1, 10.0, null, "TOKYO"));
        analytics.addSalesTrendDaily(new SalesTrend("QDC_A102", day - 10 * 86_400_000L, day, 1, 10.0, "QDCA10", "TOKYO"));

        List<ItemSales> totals = resource.getItemSalesTotalsByDate("2026-03-10", "2026-03-10");
        ItemSales a101 = totals.stream().filter(s -> s.item == Item.QDC_A101).findFirst().orElseThrow();
        assertTrue(a101.salesTotal >= 5);

        List<StoreServerSales> byDate = resource.getStoreServerSalesByDate("2026-03-10", "2026-03-10");
        assertTrue(byDate.stream().anyMatch(s -> "TOKYO".equals(s.store) && "QDCA10".equals(s.server)));

        List<ProductSales> trends = resource.itemSalesTrendsByDate("2026-03-10", "2026-03-10");
        assertTrue(trends.stream().anyMatch(p -> p.getItem() == Item.QDC_A101));
        assertTrue(resource.itemSalesTrendsByDate("2020-01-01", "2020-01-02").isEmpty());

        assertFalse(resource.salesTrendsDaily().isEmpty());
        analytics.addSalesTrend5m(new SalesTrend("QDC_A101", day, day + 300_000L, 1, 100.0, "QDCA10", "TOKYO"));
        assertFalse(resource.salesTrends5m().isEmpty());
    }

    @Test
    void averageOrderUpTime() {
        long placed = LocalDate.parse("2026-04-01").atStartOfDay(ZoneId.of("Asia/Tokyo")).toInstant().toEpochMilli()
                + 3_600_000L;
        assertEquals(0, resource.getAverageOrderUpTime("2026-04-01", "2026-04-01"));
        analytics.addQdca10LeadTime(new AssemblyLeadTime("i1", "o1", "QDC_A101", placed, placed + 60_000, 60, "QDCA10"));
        analytics.addQdca10proLeadTime(
                new AssemblyLeadTime("i2", "o2", "QDC_A103", placed, placed + 120_000, 120, "QDCA10PRO"));
        analytics.addQdca10LeadTime(new AssemblyLeadTime("i3", "o3", "QDC_A101", placed, placed, 0, "QDCA10"));
        int avg = resource.getAverageOrderUpTime("2026-04-01", "2026-04-01");
        assertEquals(90_000, avg);
        // 2 回目は、保存済みの平均を更新する経路
        assertEquals(90_000, resource.getAverageOrderUpTime("2026-04-01", "2026-04-01"));
        assertFalse(resource.qdca10LeadTimes().isEmpty());
        assertFalse(resource.qdca10proLeadTimes().isEmpty());
    }

    @Test
    void serviceHealthChecksWithInputs() {
        List<ServiceHealth> r = resource.serviceHealthChecks(List.of(
                input("Up", base + "/up"), input("Down", base + "/down"), input("Err", base + "/err"),
                input("Blank", " "), input("Bad", "http://127.0.0.1:1/none"), input("Null", null)));
        assertEquals(6, r.size());
        assertEquals("UP", r.get(0).status);
        assertEquals("DOWN", r.get(1).status);
        assertEquals("DOWN", r.get(2).status);
        assertEquals("UNKNOWN", r.get(3).status);
        assertEquals("UNKNOWN", r.get(4).status);
    }

    @Test
    void serviceHealthChecksFallsBackToEnvironment() {
        List<ServiceHealth> r = resource.serviceHealthChecks(null);
        assertEquals(6, r.size());
        assertEquals("Web", r.get(0).name);
    }

    @Test
    void serviceMetrics() {
        List<ServiceMetricsResult> r = resource.serviceMetrics(List.of(
                input("M", base + "/metrics"), input("E", base + "/err"), input("B", ""),
                input("X", "http://127.0.0.1:1/none")));
        assertEquals(4, r.size());
        assertEquals("M", r.get(0).name);
        assertTrue(resource.serviceMetrics(null).isEmpty());
        assertTrue(resource.serviceMetrics(List.of()).isEmpty());
    }

    @Test
    void appSettingsRoundTrip() {
        AppSettingsInput in = new AppSettingsInput();
        in.clusterDomains = "{\"a\":\"b\"}";
        in.serviceCluster = "{\"web\":\"a\"}";
        AppSettingsResult saved = resource.saveAppSettings(in);
        assertEquals("{\"a\":\"b\"}", saved.clusterDomains);
        AppSettingsResult loaded = resource.getAppSettings();
        assertEquals("{\"web\":\"a\"}", loaded.serviceCluster);
        // null の項目は、更新しない
        AppSettingsResult same = resource.saveAppSettings(new AppSettingsInput());
        assertEquals("{\"a\":\"b\"}", same.clusterDomains);
    }

    @Test
    void liveOrdersStatus() {
        Instant now = Instant.now();
        persistOrder("TOKYO", Item.QDC_A101, "kei", now, now, "member-1");
        persistOrder("TOKYO", Item.QDC_A102, "kei", now, null, null);
        persistOrder("TOKYO", Item.QDC_A103, "", now, null, null);
        persistOrder("TOKYO", Item.QDC_A101, "kei", now.minus(10, ChronoUnit.HOURS), null, null);
        List<LiveOrder> live = resource.liveOrders(null);
        assertTrue(live.stream().anyMatch(o -> "FULFILLED".equals(o.status)));
        assertTrue(live.stream().anyMatch(o -> "IN_PROGRESS".equals(o.status)));
        assertTrue(live.stream().anyMatch(o -> "IN_QUEUE".equals(o.status)));
        assertTrue(live.stream().noneMatch(o -> o.createdAt != null
                && Instant.parse(o.createdAt).isBefore(now.minus(5, ChronoUnit.HOURS))));
    }

    @Test
    void failedOrdersAndRetry() {
        assertNotNull(resource.failedOrders());
        OrdersResource.RetryResult missing = resource.retryOrder("no-such-order");
        assertFalse(missing.isSuccess());
        assertTrue(missing.getMessage().contains("no-such-order"));
        Order o = persistOrder("TOKYO", Item.QDC_A101, "kei", Instant.now(), null, null);
        OrdersResource.RetryResult ok = resource.retryOrder(o.getOrderId());
        assertTrue(ok.isSuccess());
        assertTrue(ok.getMessage().contains(o.getOrderId()));
    }

    @Test
    void inventoryValidation() {
        assertFalse(resource.restockInventoryItem(null, 1).success);
        assertFalse(resource.restockInventoryItem(" ", 1).success);
        assertFalse(resource.restockInventoryItem("QDC_A101", -1).success);
        // 到達できない先: 失敗として返り、例外にならない
        assertNotNull(resource.restockInventoryItem("QDC_A101", 5));
        assertNotNull(resource.warehouseInventoryLevels());
    }

    @Test
    void analyticsQueries() {
        long w = Instant.parse("2026-05-01T00:00:00Z").toEpochMilli();
        analytics.applyInventoryTurnover("QDC_A101", w, w + 3_600_000L, 2, 1);
        analytics.applyInventoryTurnover("QDC_A101", w, w + 3_600_000L, 1, 0);
        analytics.applyStockoutRisk(new StockoutRisk("QDC_A101", true, w));
        List<InventoryTurnover> turnover = resource.inventoryTurnover();
        assertTrue(turnover.stream().anyMatch(t -> t.restockRequestedCount >= 3));
        assertTrue(resource.stockoutRisk().stream().anyMatch(s -> s.atRisk));
    }

    @Test
    void customer360AndPurchases() {
        Order o = persistOrder("TOKYO", Item.QDC_A101, "kei", Instant.now(), Instant.now(), "m-1");
        Customer360 c = new Customer360("Taro Yamada", "member-0001", "TOKYO", o.getOrderId(),
                Instant.now().toEpochMilli(), 3, Instant.now().toEpochMilli());
        analytics.applyCustomer360(c);
        List<Customer360> masked = resource.customer360(true);
        List<Customer360> plain = resource.customer360(false);
        assertFalse(masked.isEmpty());
        assertTrue(plain.stream().anyMatch(p -> "Taro Yamada".equals(p.customerName)));
        assertTrue(masked.stream().noneMatch(p -> "Taro Yamada".equals(p.customerName)));
        List<CustomerPurchase> purchases = resource.customerPurchases(c.customerId);
        assertNotNull(purchases);
        assertTrue(resource.customerPurchases("unknown-customer").isEmpty());
    }

    @Test
    void zResetDataDeletesEverything() {
        persistOrder("TOKYO", Item.QDC_A101, "kei", Instant.now(), null, null);
        OrdersResource.ResetResult r = resource.resetData();
        assertTrue(r.isSuccess());
        assertTrue(r.getMessage().contains("orders="));
        assertNull(Order.find("orderId", "none").firstResult());
        assertTrue(resource.ordersForLocation("TOKYO").isEmpty());
    }
}
