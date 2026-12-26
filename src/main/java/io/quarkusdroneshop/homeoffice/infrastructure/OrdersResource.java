package io.quarkusdroneshop.homeoffice.infrastructure;

import tools.jackson.core.JacksonException;
import org.eclipse.microprofile.graphql.GraphQLException;
import java.io.IOException;
import tools.jackson.databind.json.JsonMapper;
import io.quarkus.panache.common.Parameters;
import io.quarkusdroneshop.homeoffice.domain.Item;
import io.quarkusdroneshop.homeoffice.domain.LineItem;
import io.quarkusdroneshop.homeoffice.domain.Order;
import io.quarkusdroneshop.homeoffice.domain.Store;
import io.quarkusdroneshop.homeoffice.infrastructure.domain.AppSettingsEntity;
import io.quarkusdroneshop.homeoffice.infrastructure.domain.Qdca10LineItem;
import io.quarkusdroneshop.homeoffice.infrastructure.domain.Qdca10proLineItem;
import io.quarkusdroneshop.homeoffice.infrastructure.domain.StoreServerSales;
import io.quarkusdroneshop.homeoffice.infrastructure.domain.ItemSales;
import io.quarkusdroneshop.homeoffice.infrastructure.domain.AverageOrderUpTime;
import io.quarkusdroneshop.homeoffice.viewmodels.AppSettingsInput;
import io.quarkusdroneshop.homeoffice.viewmodels.AppSettingsResult;
import io.quarkusdroneshop.homeoffice.viewmodels.FailedOrder;
import io.quarkusdroneshop.homeoffice.viewmodels.LocationOrders;
import io.quarkusdroneshop.homeoffice.viewmodels.ProductItemSales;
import io.quarkusdroneshop.homeoffice.viewmodels.ProductSales;
import org.eclipse.microprofile.graphql.GraphQLApi;
import org.eclipse.microprofile.graphql.Mutation;
import org.eclipse.microprofile.graphql.Name;
import org.eclipse.microprofile.graphql.Query;
import org.eclipse.microprofile.reactive.messaging.Channel;
import org.eclipse.microprofile.reactive.messaging.Emitter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@GraphQLApi
//@ApplicationScoped
public class OrdersResource {

    Logger logger = LoggerFactory.getLogger(OrdersResource.class);

    @Inject
    OrderService orderService;
    
    /*
    Example Query
    query orders {
        ordersForLocation(location: "TOKYO") {
            orderId
            location
            lineItems {
            id
            item
            price
            preparedBy
            }
            total
            orderPlacedTimestamp
            orderCompletedTimestamp
        }
    }
     */
    @Query
    public List<Order> ordersForLocation(String location) {
        return Order.list("location", location);
    }

    @Query
    public List<LocationOrders> getOrdersByLocation() {
        List<LocationOrders> aggregate = new ArrayList<>();
        for (Store location : Store.values()) {
            List<Order> locationOrders =  Order.list("location", location.name());
            aggregate.add(new LocationOrders(location.name(), locationOrders));
        }
        return aggregate;
    }

    @Query
    public List<ItemSales> getItemSales() {
        List<ItemSales> sales = new ArrayList<>();

        for (Item item : Item.values()) {
            long soldItems = LineItem.count("item", item);
            BigDecimal price = item.getPrice();
            ItemSales itemSales = new ItemSales();
            itemSales.item = item;
            itemSales.salesTotal = soldItems;
            itemSales.revenue = price.multiply(BigDecimal.valueOf(itemSales.salesTotal)).doubleValue();
            sales.add(itemSales);
        }
        return sales;
    }

    /*
    Example Query(データを登録します)
    query productSalesByDate {
        productSalesByDate(startDate: "2025-06-01", endDate: "2025-06-30") {
            item
            productItemSales {
            item
            saleDate
            revenue
            salesTotal
            }
        }
    }
    */
    @Transactional
    @Query
    public List<ProductSales> getProductSalesByDate(String startDate, String endDate) {
        try {
            return doGetProductSalesByDate(startDate, endDate);
        } catch (Exception e) {
            logger.error("getProductSalesByDate failed", e);
            throw e;
        }
    }

    private List<ProductSales> doGetProductSalesByDate(String startDate, String endDate) {
        Instant functionStart = Instant.now();
        Instant start = Instant.parse(startDate + "T00:00:00Z");
        Instant end = Instant.parse(endDate + "T00:00:00Z").plus(1, ChronoUnit.DAYS);
    
        //ProductSales lastProductSales = ProductSales.find("order by id desc").firstResult();
        // ProductSales lastProductSales = ProductSales.find(
        // "SELECT ps FROM ProductSales ps LEFT JOIN FETCH ps.productItemSales ORDER BY ps.id DESC")
        // .firstResult();
        // // Instant createdInstant = lastProductSales.createdTimestamp.atZone(ZoneId.systemDefault()).toInstant();
        // // List<Order> orders = (lastProductSales != null)
        // //     ? Order.findBetweenAfter(start, end, createdInstant)
        // //     : Order.findBetween(start, end);
        // Instant createdInstant;
        // if (lastProductSales != null && lastProductSales.createdTimestamp != null) {
        //     createdInstant = lastProductSales.createdTimestamp.atZone(ZoneId.systemDefault()).toInstant();
        // } else {
        //     createdInstant = Instant.EPOCH; // または start など適切な初期値
        // }
        ProductSales lastProductSales = ProductSales.find(
        "SELECT ps FROM ProductSales ps LEFT JOIN FETCH ps.productItemSales ORDER BY ps.id DESC")
            .firstResult();

        List<Order> orders;
        if (lastProductSales != null && lastProductSales.createdTimestamp != null) {
            Instant createdInstant = lastProductSales.createdTimestamp.atZone(ZoneId.systemDefault()).toInstant();
            orders = Optional.ofNullable(Order.findBetweenAfter(start, end, createdInstant))
                .orElse(Collections.emptyList());
        } else {
            orders = Optional.ofNullable(Order.findBetween(start, end))
                .orElse(Collections.emptyList());
        }

        List<Instant> dateRange = getDatesBetween(start, end);
        List<ProductSales> productSalesList = new ArrayList<>();
    
        for (Item item : Item.values()) {
            // 検索または新規作成
            ProductSales productSales = ProductSales.findByItem(item);
            if (productSales == null) {
                productSales = new ProductSales(item);
                productSales.productItemSales = new ArrayList<>();
            }
    
            // アイテムを含むオーダーだけを抽出
            List<Order> ordersWithProduct = orders.stream()
                .filter(order -> order.getLineItems().stream()
                    .anyMatch(lineItem -> lineItem.getItem().equals(item)))
                .collect(Collectors.toList());

    
            for (Instant date : dateRange) {
                Instant day = date.truncatedTo(ChronoUnit.DAYS);
    
                List<LineItem> lineItemsForDay = ordersWithProduct.stream()
                    .filter(order -> order.getOrderPlacedTimestamp().truncatedTo(ChronoUnit.DAYS).equals(day))
                    .flatMap(order -> order.getLineItems().stream()
                        .filter(lineItem -> lineItem.getItem().equals(item)))
                    .collect(Collectors.toList());
    
                long soldItems = lineItemsForDay.size();
                if (soldItems == 0) {
                    continue;
                }
    
                // 既存のレコードがある場合は更新、なければ作成
                ProductItemSales itemSales =
                    ProductItemSales.find(
                        "item = :item AND saleDate = :saleDate",
                        Parameters.with("item", item)
                                .and("saleDate", day))
                    .firstResult();
    
                if (itemSales != null) {
                    BigDecimal price = item.getPrice();
                    BigDecimal salesTotal = itemSales.salesTotal; // または getSalesTotal()
                    if (price != null && salesTotal != null) {
                        itemSales.revenue = price.multiply(salesTotal);
                    } else {
                        itemSales.revenue = BigDecimal.ZERO; // または適切なデフォルト値
                    }
                } else {
                    ProductItemSales newItemSales = new ProductItemSales(
                        item,
                        BigDecimal.valueOf(soldItems),
                        item.getPrice().multiply(BigDecimal.valueOf(soldItems)),
                        day
                    );
                    newItemSales.productSales = productSales;
                    productSales.productItemSales.add(newItemSales);
                    newItemSales.persist();
                }
            }
            
            productSales.createdTimestamp = functionStart;
            productSales.persist();
            productSalesList.add(productSales);
        }
    
        Instant functionEnd = Instant.now();
        productSalesList.sort(Comparator.comparing(ProductSales::getItem));
        return productSalesList;
    }

    /*
    query itemSalesTotalsByDate {
        itemSalesTotalsByDate(startDate: "2025-01-01", endDate: "2025-12-31") {
            item
            revenue
            salesTotal
        }
    }
     */
    /**
     * dataproduct-sales-trends-daily (Flink が FULFILLED 明細を日次ウィンドウで
     * item 別集計したもの) を AnalyticsService のキャッシュ経由で購読し、
     * 指定期間・全店舗合計を返す。以前はローカル Order/LineItem テーブルを
     * 直接集計していたが、dataproduct 由来のデータへ統一した。
     */
    @Query
    public List<ItemSales> getItemSalesTotalsByDate(String startDate, String endDate) {
        Instant start = Instant.parse(startDate + "T00:00:00Z");
        Instant end = Instant.parse(endDate + "T00:00:00Z").plus(1, ChronoUnit.DAYS);
        long startMillis = start.toEpochMilli();
        long endMillis = end.toEpochMilli();

        Map<Item, ItemSales> byItem = new HashMap<>();
        for (Item item : Item.values()) {
            byItem.put(item, new ItemSales(item, 0, 0.0));
        }

        for (io.quarkusdroneshop.homeoffice.viewmodels.SalesTrend trend : analyticsService.getSalesTrendsDaily()) {
            if (trend.windowStart < startMillis || trend.windowStart >= endMillis) {
                continue;
            }
            Item item;
            try {
                item = Item.valueOf(trend.item);
            } catch (IllegalArgumentException e) {
                continue;
            }
            ItemSales itemSales = byItem.get(item);
            itemSales.salesTotal += trend.orderCount;
            itemSales.revenue += trend.revenue;
        }

        List<ItemSales> sales = new ArrayList<>(byItem.values());
        sales.sort((itemSales, t1) -> itemSales.item.name().compareTo(t1.item.name()));
        return sales;
    }

    /*
    query {
        storeServerSales {
            server
            store
            itemSales {
            item
            salesTotal
            price
            }
        }
    }
     */
    @Query
    public List<StoreServerSales> getStoreServerSales() {
        // I have to come document this - a lot of Hashtable work to get a count of
        // unique items sold by servers by location
        List<StoreServerSales> storeServerSalesList = new ArrayList<>();

        for (Store location : Store.values()) {

            Map<String, Map<Item, ItemSales>> servers = new HashMap<>();


            //get an array of all lineItems for the location
            //this is so much easier using LINQ with entity framework in C#
            List<LineItem> locationLineItems = new ArrayList<>();
            List<Order> orders = Order.list("location", location.name());
            for ( Order order : orders) {
                locationLineItems.addAll(order.getLineItems());
            }

            //logger.debug("Location: {} : lineItems {}", location.name(), locationLineItems.size() );

            for (LineItem lineItem : locationLineItems) {
               if (servers.containsKey(lineItem.getPreparedBy())) {
                   //logger.debug("servers contains key: {}",lineItem.getPreparedBy());

                   Map<Item, ItemSales> items = servers.get(lineItem.getPreparedBy());

                   if (items.containsKey(lineItem.getItem())) {
                       //update
                       ItemSales itemSales = (ItemSales) items.get(lineItem.getItem());
                       itemSales.salesTotal  = itemSales.salesTotal + 1;
                       itemSales.revenue = itemSales.revenue + lineItem.getPrice().doubleValue();
                       items.put(lineItem.getItem(), itemSales);
                   }  else  {
                       //new
                       ItemSales itemSales = new ItemSales(lineItem.getItem(), 1, lineItem.getPrice().doubleValue());
                       items.put(lineItem.getItem(), itemSales);
                   }
                   servers.put(lineItem.getPreparedBy(), items);

               }  else  {
                   Map<Item, ItemSales> items = new HashMap<>();
                   ItemSales itemSales = new ItemSales(lineItem.getItem(), 1, lineItem.getPrice().doubleValue());
                   items.put(lineItem.getItem(), itemSales);

                   //logger.debug("Adding to core - item: {}, array: {}",lineItem.getPreparedBy(), items.size());
                   servers.put(lineItem.getPreparedBy(), items);
               }
            }

            servers.forEach((key, value) ->  {
                String server = (String) key;
                Map<Item, ItemSales> itemSalesMap = value;

                StoreServerSales sales = new StoreServerSales();
                sales.store = location.name();
                sales.server = server;

                sales.itemSales = new ArrayList<>(itemSalesMap.values());
                storeServerSalesList.add(sales);
            });

        }
        return storeServerSalesList;
    }


    /*
    query {
        storeServerSalesByDate(startDate: "2025-01-01", endDate: "2025-12-31") {
            server
            store
            itemSales {
            item
            salesTotal
            revenue
            }
        }
    }
     */
    /**
     * dataproduct-sales-trends-daily を AnalyticsService のキャッシュ経由で購読し、
     * 指定期間・店舗(location)別・組立ライン(assemblyLine = QDCA10/QDCA10PRO を
     * server 相当として扱う)別に集計する。以前はローカル Order/LineItem テーブルを
     * 直接集計していたが、dataproduct 由来のデータへ統一した。
     */
    @Query
    public List<StoreServerSales> getStoreServerSalesByDate(String startDate, String endDate) {

        Instant start = Instant.parse(startDate + "T00:00:00Z");
        Instant end = Instant.parse(endDate + "T00:00:00Z").plus(1, ChronoUnit.DAYS);
        long startMillis = start.toEpochMilli();
        long endMillis = end.toEpochMilli();

        // store|server -> item -> ItemSales
        Map<String, Map<Item, ItemSales>> byStoreServer = new HashMap<>();

        for (io.quarkusdroneshop.homeoffice.viewmodels.SalesTrend trend : analyticsService.getSalesTrendsDaily()) {
            if (trend.windowStart < startMillis || trend.windowStart >= endMillis) {
                continue;
            }
            if (trend.location == null || trend.assemblyLine == null) {
                continue;
            }

            Item item;
            try {
                item = Item.valueOf(trend.item);
            } catch (IllegalArgumentException e) {
                continue;
            }

            String key = trend.location + "|" + trend.assemblyLine;
            Map<Item, ItemSales> itemMap = byStoreServer.computeIfAbsent(key, k -> new HashMap<>());
            itemMap.compute(item, (k, v) -> {
                if (v == null) {
                    return new ItemSales(item, trend.orderCount, trend.revenue);
                } else {
                    v.salesTotal += trend.orderCount;
                    v.revenue += trend.revenue;
                    return v;
                }
            });
        }

        List<StoreServerSales> storeServerSalesList = new ArrayList<>();
        for (Map.Entry<String, Map<Item, ItemSales>> entry : byStoreServer.entrySet()) {
            String[] parts = entry.getKey().split("\\|", 2);
            StoreServerSales serverSales = new StoreServerSales();
            serverSales.store = parts[0];
            serverSales.server = parts[1];
            serverSales.itemSales = new ArrayList<>(entry.getValue().values());
            storeServerSalesList.add(serverSales);
        }

        return storeServerSalesList;
    }

    /**
     * dataproduct-assembly-lead-time-qdca10 / qdca10pro (Flink がジョブ完了イベントから
     * placedAt/fulfilledAt/leadTimeSeconds を算出したもの) を AnalyticsService の
     * キャッシュ経由で購読し、指定期間の平均をミリ秒で返す。以前はローカル Order
     * テーブルを直接集計していたが、dataproduct 由来のデータへ統一した。
     */
    @Transactional
    @Query
    public int getAverageOrderUpTime(String startDate, String endDate) {
        logger.info("### averageOrderUpTime resolver called ###");

        Instant now = Instant.now();

        // JST → UTC に変換
        ZonedDateTime startJst = LocalDate.parse(startDate).atStartOfDay(ZoneId.of("Asia/Tokyo"));
        long startMillis = startJst.toInstant().toEpochMilli();

        ZonedDateTime endJst = LocalDate.parse(endDate).plusDays(1).atStartOfDay(ZoneId.of("Asia/Tokyo"));
        long endMillis = endJst.toInstant().toEpochMilli();

        List<io.quarkusdroneshop.homeoffice.viewmodels.AssemblyLeadTime> leadTimes = new ArrayList<>();
        leadTimes.addAll(analyticsService.getQdca10LeadTimes());
        leadTimes.addAll(analyticsService.getQdca10proLeadTimes());

        double totalMillis = 0;
        int validCount = 0;

        for (io.quarkusdroneshop.homeoffice.viewmodels.AssemblyLeadTime leadTime : leadTimes) {
            if (leadTime.placedAt < startMillis || leadTime.placedAt >= endMillis) {
                continue;
            }

            double millis = leadTime.leadTimeSeconds * 1000.0;
            if (millis < 1.0) {
                continue;
            }

            totalMillis += millis;
            validCount++;
        }

        if (validCount == 0) {
            logger.warn("No valid orders -> return 0.0");
            return 0;
        }

        double avgMillis = totalMillis / validCount;
        avgMillis = Math.min(10_000_000.0, avgMillis);

        // デモ用に最新レコード更新（DB保存は整数ミリ秒）
        AverageOrderUpTime latest = AverageOrderUpTime.find("order by calculatedAt desc").firstResult();
        if (latest == null) {
            latest = new AverageOrderUpTime();
            latest.averageTime = (int) Math.round(avgMillis);
            latest.orderCount = validCount;
        } else {
            double oldTotal = (double) latest.averageTime * latest.orderCount;
            int newCount = latest.orderCount + validCount;
            latest.averageTime = (int) Math.min(10_000_000.0, (oldTotal + totalMillis) / newCount);
            latest.orderCount = newCount;
        }

        latest.calculatedAt = now;
        latest.persist();

        // ミリ秒のまま返す
        return (int) avgMillis;
    }

    public static List<Instant> getDatesBetween(Instant startDate, Instant endDate) {
        long numOfDaysBetween = ChronoUnit.DAYS.between(startDate, endDate);
        return IntStream.range(0, (int) numOfDaysBetween)
            .mapToObj(i -> startDate.plus(i, ChronoUnit.DAYS))
            .collect(Collectors.toList());
    }

    /**
     * 各マイクロサービスの /q/health を確認してステータスを返す。
     * フロントエンドの Cluster Settings で設定したURLリストを inputs として受け取る。
     * inputs が空の場合は環境変数 HEALTH_URL_<NAME> にフォールバックする。
     */
    @Query
    public List<io.quarkusdroneshop.homeoffice.viewmodels.ServiceHealth> serviceHealthChecks(
            List<io.quarkusdroneshop.homeoffice.viewmodels.ServiceHealthInput> inputs) {

        Map<String, String> services = new LinkedHashMap<>();
        if (inputs != null && !inputs.isEmpty()) {
            for (io.quarkusdroneshop.homeoffice.viewmodels.ServiceHealthInput input : inputs) {
                services.put(input.getName(), input.getUrl() != null ? input.getUrl() : "");
            }
        } else {
            // フォールバック: 環境変数から読み取る
            services.put("Web",        System.getenv().getOrDefault("HEALTH_URL_WEB",       ""));
            services.put("Counter",    System.getenv().getOrDefault("HEALTH_URL_COUNTER",   ""));
            services.put("QDCA10",     System.getenv().getOrDefault("HEALTH_URL_QDCA10",    ""));
            services.put("QDCA10Pro",  System.getenv().getOrDefault("HEALTH_URL_QDCA10PRO", ""));
            services.put("Inventory",  System.getenv().getOrDefault("HEALTH_URL_INVENTORY", ""));
            services.put("Homeoffice", System.getenv().getOrDefault("HEALTH_URL_HOMEOFFICE",
                    "http://localhost:8080/q/health"));
        }

        HttpClient http = HttpClient.newBuilder()
            .connectTimeout(java.time.Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

        List<io.quarkusdroneshop.homeoffice.viewmodels.ServiceHealth> results = new ArrayList<>();
        for (Map.Entry<String, String> entry : services.entrySet()) {
            String name = entry.getKey();
            String url  = entry.getValue();
            if (url == null || url.isBlank()) {
                results.add(new io.quarkusdroneshop.homeoffice.viewmodels.ServiceHealth(name, "UNKNOWN",
                        "URL not configured"));
                continue;
            }
            try {
                HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(java.time.Duration.ofSeconds(5))
                    .GET()
                    .build();
                HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
                String body = res.body();
                boolean isUp = res.statusCode() == 200
                    && (body.contains("\"status\":\"UP\"") || body.contains("\"status\": \"UP\""));
                String status = isUp ? "UP" : "DOWN";
                results.add(new io.quarkusdroneshop.homeoffice.viewmodels.ServiceHealth(name, status, body));
            } catch (Exception e) {
                logger.warn("Health check failed for {}: {}", name, e.getMessage());
                results.add(new io.quarkusdroneshop.homeoffice.viewmodels.ServiceHealth(name, "UNKNOWN",
                        e.getMessage()));
            }
        }
        return results;
    }

    /**
     * 各マイクロサービスの /q/metrics を取得し、CPU・メモリ・スレッド数を返す。
     */
    @Query
    public List<io.quarkusdroneshop.homeoffice.viewmodels.ServiceMetricsResult> serviceMetrics(
            List<io.quarkusdroneshop.homeoffice.viewmodels.ServiceHealthInput> inputs) {

        Map<String, String> services = new LinkedHashMap<>();
        if (inputs != null && !inputs.isEmpty()) {
            for (io.quarkusdroneshop.homeoffice.viewmodels.ServiceHealthInput input : inputs) {
                services.put(input.getName(), input.getUrl() != null ? input.getUrl() : "");
            }
        }

        HttpClient http = HttpClient.newBuilder()
            .connectTimeout(java.time.Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

        List<io.quarkusdroneshop.homeoffice.viewmodels.ServiceMetricsResult> results = new ArrayList<>();
        for (Map.Entry<String, String> entry : services.entrySet()) {
            String name = entry.getKey();
            String url  = entry.getValue();
            if (url == null || url.isBlank()) {
                results.add(new io.quarkusdroneshop.homeoffice.viewmodels.ServiceMetricsResult(name,
                        "URL not configured"));
                continue;
            }
            try {
                HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(java.time.Duration.ofSeconds(5))
                    .GET()
                    .build();
                HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
                if (res.statusCode() != 200) {
                    results.add(new io.quarkusdroneshop.homeoffice.viewmodels.ServiceMetricsResult(name,
                            "HTTP " + res.statusCode()));
                    continue;
                }
                results.add(parsePrometheusMetrics(name, res.body()));
            } catch (Exception e) {
                logger.warn("Metrics fetch failed for {}: {}", name, e.getMessage());
                results.add(new io.quarkusdroneshop.homeoffice.viewmodels.ServiceMetricsResult(name, e.getMessage()));
            }
        }
        return results;
    }

    private io.quarkusdroneshop.homeoffice.viewmodels.ServiceMetricsResult parsePrometheusMetrics(String name,
            String body) {
        double cpuUsage = 0;
        long heapUsed = 0;
        long heapMax = 0;
        long nonHeapUsed = 0;
        int liveThreads = 0;
        double uptime = 0;

        for (String line : body.split("\n")) {
            if (line.startsWith("#")) {
                continue;
            }
            try {
                if (line.startsWith("system_cpu_usage ")) {
                    cpuUsage = Double.parseDouble(line.split(" ")[1]);
                } else if (line.startsWith("jvm_memory_used_bytes{") && line.contains("area=\"heap\"")) {
                    heapUsed += (long) Double.parseDouble(line.substring(line.lastIndexOf(' ') + 1));
                } else if (line.startsWith("jvm_memory_used_bytes{") && line.contains("area=\"nonheap\"")) {
                    nonHeapUsed += (long) Double.parseDouble(line.substring(line.lastIndexOf(' ') + 1));
                } else if (line.startsWith("jvm_memory_max_bytes{") && line.contains("area=\"heap\"")) {
                    double v = Double.parseDouble(line.substring(line.lastIndexOf(' ') + 1));
                    if (v > 0) {
                        heapMax += (long) v;
                    }
                } else if (line.startsWith("jvm_threads_live_threads ")) {
                    liveThreads = (int) Double.parseDouble(line.split(" ")[1]);
                } else if (line.startsWith("process_uptime_seconds ")) {
                    uptime = Double.parseDouble(line.split(" ")[1]);
                }
            } catch (NumberFormatException ignored) {  }
        }
        return new io.quarkusdroneshop.homeoffice.viewmodels.ServiceMetricsResult(name, cpuUsage, heapUsed, heapMax,
                nonHeapUsed, liveThreads, uptime);
    }

    /** クラスタ設定をDBから取得 */
    @Query
    public AppSettingsResult getAppSettings() {
        AppSettingsEntity e = AppSettingsEntity.load();
        return new AppSettingsResult(e.clusterDomains, e.serviceCluster);
    }

    /** クラスタ設定をDBに保存（upsert） */
    @Mutation
    @Transactional
    public AppSettingsResult saveAppSettings(AppSettingsInput input) {
        AppSettingsEntity e = AppSettingsEntity.load();
        if (input.clusterDomains != null) {
            e.clusterDomains = input.clusterDomains;
        }
        if (input.serviceCluster != null) {
            e.serviceCluster = input.serviceCluster;
        }
        e.persist();
        return new AppSettingsResult(e.clusterDomains, e.serviceCluster);
    }

    /**
     * 直近の注文を返す。時間を指定しなければ 4 時間 (ライブボード用)。ダッシュボードの推移は 24 時間を指定する (上限 24)。
     * status は orderCompletedTimestamp / lineItem.preparedBy から推定する。
     */
    @Query
    public List<io.quarkusdroneshop.homeoffice.viewmodels.LiveOrder> liveOrders(@Name("hours") Integer hours) {
        int range = hours == null ? 4 : Math.max(1, Math.min(24, hours));
        Instant since = Instant.now().minus(range, ChronoUnit.HOURS);
        List<Order> orders = Order.find(
            "orderPlacedTimestamp >= :since ORDER BY orderPlacedTimestamp DESC",
            Parameters.with("since", since)
        ).list();

        List<io.quarkusdroneshop.homeoffice.viewmodels.LiveOrder> result = new ArrayList<>();
        for (Order o : orders) {
            // item: 最初の lineItem の item 名
            String itemName = (o.getLineItems() != null && !o.getLineItems().isEmpty())
                ? o.getLineItems().iterator().next().getItem().name()
                : "UNKNOWN";

            // madeBy: 最初の lineItem の preparedBy
            String madeBy = (o.getLineItems() != null && !o.getLineItems().isEmpty())
                ? o.getLineItems().iterator().next().getPreparedBy()
                : null;

            // status 判定
            String status;
            if (o.getOrderCompletedTimestamp() != null) {
                status = "FULFILLED";
            } else if (madeBy != null && !madeBy.isBlank()) {
                status = "IN_PROGRESS";
            } else {
                status = "IN_QUEUE";
            }

            // name: loyaltyMemberId があれば使用、なければ orderId 末尾 8 文字
            String name = (o.getCustomerLoyaltyId() != null && !o.getCustomerLoyaltyId().isBlank())
                ? o.getCustomerLoyaltyId()
                : o.getOrderId().substring(Math.max(0, o.getOrderId().length() - 8));

            String createdAt = o.getOrderPlacedTimestamp() != null
                ? o.getOrderPlacedTimestamp().toString() : null;
            String updatedAt = o.getOrderCompletedTimestamp() != null
                ? o.getOrderCompletedTimestamp().toString() : null;

            result.add(new io.quarkusdroneshop.homeoffice.viewmodels.LiveOrder(
                o.getOrderId(), name, itemName, status, madeBy, o.getLocation(), createdAt, updatedAt
            ));
        }
        return result;
    }

    @Inject
    DlqService dlqService;

    /**
     * Kafka DLQ トピック (homeoffice-orders-dlq) の現在の内容 (status=FAILED の注文) を返す。
     * 30 分以上未完了の注文は DlqService が定期的に DLQ トピックへ publish する。
     */
    @Query
    public List<FailedOrder> failedOrders() {
        return dlqService.failedOrders();
    }

    @Inject
    @Channel(io.quarkusdroneshop.homeoffice.infrastructure.KafkaTopics.ORDER_RETRY_OUT)
    Emitter<String> orderRetryEmitter;

    /**
     * 要対応注文のリトライ: Kafka に再処理リクエストを送信する。
     * 実際の状態更新（preparedBy クリア・In Queue への復帰）は
     * KafkaService#onOrderRetryRequested が非同期に行う。
     */
    @Mutation
    public RetryResult retryOrder(String orderId) {
        Order order = Order.find("orderId", orderId).firstResult();
        if (order == null) {
            return new RetryResult(false, "注文 " + orderId + " が見つかりません");
        }
        orderRetryEmitter.send(orderId);
        dlqService.markRetried(orderId);
        return new RetryResult(true, "注文 " + orderId + " をリトライキューに送信しました");
    }

    public static class RetryResult {
        public boolean success;
        public String message;
        public RetryResult() {}
        public RetryResult(boolean success, String message) {
            this.success = success;
            this.message = message;
        }
        public boolean isSuccess() {
            return success;
        }
        public String getMessage()  {
            return message;
        }
    }

    /**
     * 全注文データをリセットする。
     * FK 制約に従い以下の順で削除:
     *   lineItems → itemsales / qdca10lineitems / qdca10prolineitems
     *   → orders → storeserversales → productitemsales → productsales → averageorderuptime
     */
    @Mutation
    @Transactional
    public ResetResult resetData() {
        logger.warn("### resetData mutation called — deleting all order data ###");
        try {
            long lineItems       = LineItem.deleteAll();
            long itemSales       = ItemSales.deleteAll();
            long qdca10Items     = Qdca10LineItem.deleteAll();
            long qdca10proItems  = Qdca10proLineItem.deleteAll();
            long orders          = Order.deleteAll();
            long storeServerSales = StoreServerSales.deleteAll();
            long productItemSales = ProductItemSales.deleteAll();
            long productSales    = ProductSales.deleteAll();
            long avgOrderUpTime  = AverageOrderUpTime.deleteAll();

            String summary = String.format(
                "orders=%d, lineItems=%d, itemSales=%d, storeServerSales=%d, "
                + "productSales=%d, productItemSales=%d, avgOrderUpTime=%d",
                orders, lineItems, itemSales, storeServerSales,
                productSales, productItemSales, avgOrderUpTime);
            logger.info("resetData complete: {}", summary);
            return new ResetResult(true, "データをリセットしました。" + summary);
        } catch (Exception e) {
            logger.error("resetData failed", e);
            return new ResetResult(false, "リセット失敗: " + e.getMessage());
        }
    }

    public static class ResetResult {
        public boolean success;
        public String message;
        public ResetResult() {}
        public ResetResult(boolean success, String message) {
            this.success = success;
            this.message = message;
        }
        public boolean isSuccess() {
            return success;
        }
        public String getMessage()  {
            return message;
        }
    }

    /**
     * inventory サービス (bsite) の REST API ベース URL。inventory-in (Kafka) は
     * asite のミラートピックしか購読しておらず csite からは到達できないため、
     * 在庫管理ページはこの REST API 経由で直接操作する。
     */
    private String inventoryApiUrl() {
        // 空文字 (ConfigMap キー未設定のまま焼き込まれた場合) は未設定と同じ扱いにする
        String v = System.getenv("INVENTORY_API_URL");
        return (v == null || v.isBlank())
                ? "http://inventory-quarkusdroneshop-demo.apps.ocp.659hh.sandbox2372.opentlc.com" : v;
    }

    /** 在庫管理ページ用: 全品目の現在庫を取得する。 */
    @Query
    public List<io.quarkusdroneshop.homeoffice.viewmodels.InventoryLevel> warehouseInventoryLevels() {
        HttpClient http = HttpClient.newBuilder()
            .connectTimeout(java.time.Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
        try {
            HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(inventoryApiUrl() + "/inventory"))
                .timeout(java.time.Duration.ofSeconds(5))
                .header("Accept", "application/json")
                .GET()
                .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) {
                logger.warn("inventoryLevels: inventory service returned HTTP {}", res.statusCode());
                return Collections.emptyList();
            }
            tools.jackson.databind.ObjectMapper mapper = new JsonMapper();
            tools.jackson.databind.JsonNode root = mapper.readTree(res.body());
            List<io.quarkusdroneshop.homeoffice.viewmodels.InventoryLevel> levels = new ArrayList<>();
            if (root.isArray()) {
                for (tools.jackson.databind.JsonNode node : root) {
                    levels.add(new io.quarkusdroneshop.homeoffice.viewmodels.InventoryLevel(
                        node.path("item").asString(),
                        node.path("inStockQuantity").asInt()));
                }
            }
            levels.sort(Comparator.comparing(l -> l.item));
            return levels;
        } catch (Exception e) {
            logger.warn("inventoryLevels: failed to reach inventory service: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * 在庫管理ページ用: 品目の在庫数を更新する。quantity=0 を指定すると欠品扱いになる。
     */
    @Mutation
    public io.quarkusdroneshop.homeoffice.viewmodels.RestockResult restockInventoryItem(String item, int quantity) {
        if (item == null || item.isBlank()) {
            return new io.quarkusdroneshop.homeoffice.viewmodels.RestockResult(false, "item is required", null);
        }
        if (quantity < 0) {
            return new io.quarkusdroneshop.homeoffice.viewmodels.RestockResult(false, "quantity must be >= 0", null);
        }

        HttpClient http = HttpClient.newBuilder()
            .connectTimeout(java.time.Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
        try {
            String body = String.format("{\"item\":\"%s\",\"quantity\":%d}", item, quantity);
            HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(inventoryApiUrl() + "/inventory/restock"))
                .timeout(java.time.Duration.ofSeconds(5))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) {
                logger.warn("restockInventoryItem: inventory service returned HTTP {}: {}", res.statusCode(),
                        res.body());
                return new io.quarkusdroneshop.homeoffice.viewmodels.RestockResult(
                    false, "inventory service returned HTTP " + res.statusCode(), null);
            }
            tools.jackson.databind.ObjectMapper mapper = new JsonMapper();
            tools.jackson.databind.JsonNode node = mapper.readTree(res.body());
            io.quarkusdroneshop.homeoffice.viewmodels.InventoryLevel level =
                    new io.quarkusdroneshop.homeoffice.viewmodels.InventoryLevel(
                node.path("item").asString(), node.path("inStockQuantity").asInt());
            String message = quantity == 0
                ? item + " を欠品にしました"
                : item + " の在庫を " + quantity + " に更新しました";
            return new io.quarkusdroneshop.homeoffice.viewmodels.RestockResult(true, message, level);
        } catch (Exception e) {
            logger.warn("restockInventoryItem: failed to reach inventory service: {}", e.getMessage());
            return new io.quarkusdroneshop.homeoffice.viewmodels.RestockResult(
                false, "inventory service unreachable: " + e.getMessage(), null);
        }
    }

    /** 在庫管理ページ用: オプション部品の現在庫を取得する。取得できないときはエラーにする (空の一覧と区別する)。 */
    @Query
    public List<io.quarkusdroneshop.homeoffice.viewmodels.PartStockLevel> warehousePartLevels()
            throws GraphQLException {
        try {
            HttpResponse<String> res = callInventory(HttpRequest.newBuilder()
                    .uri(URI.create(inventoryApiUrl() + "/inventory/parts"))
                    .GET());
            if (res.statusCode() != 200) {
                throw new GraphQLException("inventory service returned HTTP " + res.statusCode());
            }
            List<io.quarkusdroneshop.homeoffice.viewmodels.PartStockLevel> levels = new ArrayList<>();
            for (tools.jackson.databind.JsonNode node : new JsonMapper().readTree(res.body())) {
                levels.add(toPartLevel(node));
            }
            return levels;
        } catch (IOException | InterruptedException | IllegalArgumentException | JacksonException e) {
            logger.warn("warehousePartLevels: failed to reach inventory service: {}", e.getMessage());
            throw new GraphQLException("inventory service unreachable: " + e.getMessage());
        }
    }

    /** 在庫管理ページ用: 部品の在庫数と、補充にかかる秒数を更新する。 */
    @Mutation
    public io.quarkusdroneshop.homeoffice.viewmodels.PartRestockResult restockPart(
            String partId, int quantity, Integer restockSeconds) {
        if (partId == null || !partId.matches("[A-Z0-9_]+")) {
            return partResult(false, "partId is required (A-Z, 0-9, _)", null);
        }
        if (quantity < 0 || (restockSeconds != null && restockSeconds < 0)) {
            return partResult(false, "quantity and restockSeconds must be >= 0", null);
        }
        try {
            Map<String, Object> body = new HashMap<>();
            body.put("partId", partId);
            body.put("quantity", quantity);
            if (restockSeconds != null) {
                body.put("restockSeconds", restockSeconds);
            }
            HttpResponse<String> res = callInventory(HttpRequest.newBuilder()
                    .uri(URI.create(inventoryApiUrl() + "/inventory/parts/restock"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(new JsonMapper().writeValueAsString(body))));
            if (res.statusCode() != 200) {
                return partResult(false, "inventory service returned HTTP " + res.statusCode(), null);
            }
            return partResult(true, partId + " の在庫を " + quantity + " に更新しました",
                    toPartLevel(new JsonMapper().readTree(res.body())));
        } catch (IOException | InterruptedException | IllegalArgumentException | JacksonException e) {
            logger.warn("restockPart: failed to reach inventory service: {}", e.getMessage());
            return partResult(false, "inventory service unreachable: " + e.getMessage(), null);
        }
    }

    private static HttpResponse<String> callInventory(HttpRequest.Builder request)
            throws IOException, InterruptedException {
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(java.time.Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        return http.send(request.timeout(java.time.Duration.ofSeconds(5)).header("Accept", "application/json").build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static io.quarkusdroneshop.homeoffice.viewmodels.PartStockLevel toPartLevel(
            tools.jackson.databind.JsonNode node) {
        return new io.quarkusdroneshop.homeoffice.viewmodels.PartStockLevel(
                node.path("partId").asString(), node.path("quantity").asInt(), node.path("restockSeconds").asInt());
    }

    private static io.quarkusdroneshop.homeoffice.viewmodels.PartRestockResult partResult(
            boolean success, String message, io.quarkusdroneshop.homeoffice.viewmodels.PartStockLevel level) {
        return new io.quarkusdroneshop.homeoffice.viewmodels.PartRestockResult(success, message, level);
    }

    @Inject
    AnalyticsService analyticsService;

    /** 分析ダッシュボード用: 品目別売上 (5分窓, 直近分)。 */
    @Query
    public List<io.quarkusdroneshop.homeoffice.viewmodels.SalesTrend> salesTrends5m() {
        return analyticsService.getSalesTrends5m();
    }

    /** 分析ダッシュボード用: 品目別売上 (日次窓)。 */
    @Query
    public List<io.quarkusdroneshop.homeoffice.viewmodels.SalesTrend> salesTrendsDaily() {
        return analyticsService.getSalesTrendsDaily();
    }

    /**
     * Item Sales Trends チャート用: dataproduct-real-time-sales-trends (salesTrendsDaily)
     * を日付範囲・品目別に整形して返す。旧 productSalesByDate (Order/LineItem からの
     * ローカルDB集計) と同じ形状 (ProductSales/ProductItemSales) で返すことで
     * フロントエンドの変更を最小限にする。ここで生成するインスタンスは表示専用の
     * 一時オブジェクトであり永続化しない。
     */
    @Query
    public List<ProductSales> itemSalesTrendsByDate(String startDate, String endDate) {
        Instant start = Instant.parse(startDate + "T00:00:00Z");
        Instant end = Instant.parse(endDate + "T00:00:00Z").plus(1, ChronoUnit.DAYS);

        Map<Item, ProductSales> byItem = new EnumMap<>(Item.class);
        for (io.quarkusdroneshop.homeoffice.viewmodels.SalesTrend trend : analyticsService.getSalesTrendsDaily()) {
            Instant windowStart = Instant.ofEpochMilli(trend.windowStart);
            if (windowStart.isBefore(start) || !windowStart.isBefore(end)) {
                continue;
            }
            Item item;
            try {
                item = Item.valueOf(trend.item);
            } catch (IllegalArgumentException e) {
                continue;
            }
            ProductSales productSales = byItem.computeIfAbsent(item, ProductSales::new);
            productSales.addProductItemSale(new ProductItemSales(
                item,
                BigDecimal.valueOf(trend.orderCount),
                BigDecimal.valueOf(trend.revenue),
                windowStart));
        }
        return new ArrayList<>(byItem.values());
    }

    /** 分析ダッシュボード用: QDCA10 の明細単位リードタイム (PLACED→FULFILLED)。 */
    @Query
    public List<io.quarkusdroneshop.homeoffice.viewmodels.AssemblyLeadTime> qdca10LeadTimes() {
        return analyticsService.getQdca10LeadTimes();
    }

    /** 分析ダッシュボード用: QDCA10pro の明細単位リードタイム (PLACED→FULFILLED)。 */
    @Query
    public List<io.quarkusdroneshop.homeoffice.viewmodels.AssemblyLeadTime> qdca10proLeadTimes() {
        return analyticsService.getQdca10proLeadTimes();
    }

    /** 分析ダッシュボード用: 品目別の補充要求数/欠品キャンセル数 (1時間窓)。 */
    @Query
    public List<io.quarkusdroneshop.homeoffice.viewmodels.InventoryTurnover> inventoryTurnover() {
        return analyticsService.getInventoryTurnover();
    }

    /** 分析ダッシュボード用: 品目別の現在の欠品リスク状態。 */
    @Query
    public List<io.quarkusdroneshop.homeoffice.viewmodels.StockoutRisk> stockoutRisk() {
        return analyticsService.getStockoutRisk();
    }

    /**
     * Customer 360 データプロダクト (dataproduct-customer-360) の顧客プロファイル一覧。
     * 個人情報を含むため既定ではマスク (氏名・会員ID を一部伏せる)。masked=false で全項目を返す。
     */
    @Query
    public List<io.quarkusdroneshop.homeoffice.viewmodels.Customer360> customer360(
            @org.eclipse.microprofile.graphql.DefaultValue("true")
            @org.eclipse.microprofile.graphql.Name("masked") boolean masked) {
        List<io.quarkusdroneshop.homeoffice.viewmodels.Customer360> all = analyticsService.getCustomer360();
        return masked
            ? all.stream().map(io.quarkusdroneshop.homeoffice.viewmodels.Customer360::masked)
                    .collect(java.util.stream.Collectors.toList())
            : all;
    }

    /** 納期遵守分析 (dataproduct-delivery-performance)。明細ごと、完了が新しい順。 */
    @Query
    public List<io.quarkusdroneshop.homeoffice.viewmodels.DeliveryPerformance> deliveryPerformance() {
        return analyticsService.getDeliveryPerformance();
    }

    /** 顧客 (customerId = Customer360.customerId) の購入履歴。注文DBに明細があれば品目・金額を付ける。 */
    @Query
    @Transactional
    public List<io.quarkusdroneshop.homeoffice.viewmodels.CustomerPurchase> customerPurchases(
            @org.eclipse.microprofile.graphql.Name("customerId") String customerId) {
        List<io.quarkusdroneshop.homeoffice.viewmodels.CustomerPurchase> list =
                analyticsService.getPurchases(customerId);
        for (var p : list) {
            try {
                Order o = Order.findById(p.orderId);
                if (o != null && o.getLineItems() != null) {
                    p.items = o.getLineItems().stream().map(li -> li.getItem().name())
                            .collect(java.util.stream.Collectors.toList());
                    p.total = o.getLineItems().stream().map(li -> li.getPrice()).filter(java.util.Objects::nonNull)
                        .mapToDouble(java.math.BigDecimal::doubleValue).sum();
                }
            } catch (Exception e) {
                logger.debug("order lookup failed for {}", p.orderId, e);
            }
        }
        return list;
    }
}
