# homeoffice-backend

Quarkus ベースの GraphQL API サービス。複数店舗の売上・注文データを集計し、ホームオフィスダッシュボード UI (`homeoffice-ui`) に提供します。

- **バージョン**: 2.0.4
- **Quarkus**: 4.0.1
- **主要ライブラリ**: SmallRye GraphQL, Hibernate ORM Panache, JDBC PostgreSQL, SmallRye Reactive Messaging (Kafka), Flyway

## アーキテクチャ

```
homeoffice-ui
    │  (GraphQL over HTTPS)
    ▼
homeoffice-backend  ──Kafka consumer──▶  データプロダクトの出力トピック (下表)
                                    ──Kafka consumer──▶  shop-asite.loyalty-updates
                    ──PostgreSQL──▶  droneshopdb (schema: droneshop)
```

## GraphQL API エンドポイント

`/graphql` (SmallRye GraphQL)

| Query | 説明 |
|---|---|
| `ordersForLocation(location)` | 指定ロケーションの注文一覧 |
| `getOrdersByLocation` | 全ロケーションの注文集計 |
| `getItemSales` | 商品別売上合計 |
| `getItemSalesTotalsByDate(startDate, endDate)` | 期間別・商品別売上合計 |
| `getProductSalesByDate(startDate, endDate)` | 日別・商品別売上推移（DB永続化） |
| `getStoreServerSales` | 店舗別・サーバー別売上 |
| `getStoreServerSalesByDate(startDate, endDate)` | 期間指定・店舗別・サーバー別売上 |
| `getAverageOrderUpTime(startDate, endDate)` | 平均注文処理時間（ミリ秒） |
| `liveOrders(hours)` | ライブ注文（IN_QUEUE / IN_PROGRESS / FULFILLED）。指定しなければ直近4時間、上限は24時間 |
| `warehouseInventoryLevels` | 機材の在庫数 (inventory から取得) |
| `warehousePartLevels` | オプション部品の在庫数と、補充にかかる秒数 (inventory から取得。取得できなければエラー) |

| Mutation | 説明 |
|---|---|
| `restockInventoryItem(item, quantity)` | 機材の在庫の変更を依頼 |
| `restockPart(partId, quantity, restockSeconds)` | 部品の在庫数と補充秒数の変更を依頼 |

GraphQL UI: `/q/graphql-ui` (always-include=true)

## Kafka トピック

| チャネル | トピック | 方向 |
|---|---|---|
他ドメインのトピックを直接読まず、データプロダクトの出力トピックを読む。

| チャネル | トピック | 方向 | 由来 |
|---|---|---|---|
| orders-created / orders-updated | `shop-asite.dataproduct-order-events` | 受信 | OrderEvents (`ORDER_PLACED` ほか。明細単位なので `OrderAssemblyAggregator` が注文にまとめる) |
| sales-trends-5m / sales-trends-daily | `dataproduct-sales-trends-5m` / `dataproduct-sales-trends-daily` | 受信 | Real-time Sales Trends |
| lead-time-qdca10 / lead-time-qdca10pro | `dataproduct-assembly-lead-time-qdca10` / `…-qdca10pro` | 受信 | Assembly Lead Time |
| inventory-turnover | `shop-asite.inventory_turnover` | 受信 | Inventory Analytics |
| stockout-risk | `shop-asite.dataproduct-stockout-risk` | 受信 | Inventory Analytics |
| customer-360 | `shop-bsite.dataproduct-customer-360` | 受信 | Customer 360 |
| component-stock | `shop-bsite.dataproduct-component-stock-quantity` | 受信 | inventory (機体の在庫数) |
| parts-stock | `shop-bsite.dataproduct-parts-stock` | 受信 | inventory (オプション部品の在庫) |
| parts-restock | `request-parts-restock` | 送信 | inventory (部品の補充の依頼) |
| inventory-restock | `request-inventory-restock` | 送信 | inventory (機体の在庫の変更の依頼) |

正は `src/main/resources/application.properties`。

## CORS 設定

`CorsRouteFilter.java` (Vert.x `@RouteFilter` / `@ApplicationScoped`) が SmallRye GraphQL より先に OPTIONS プリフライトを処理し、`Access-Control-Allow-Origin: *` を返します。これは SmallRye GraphQL が Quarkus CORS フィルターより先に OPTIONS を横取りするための回避策です。

## ローカル開発

### 前提条件

- JDK 17 以上
- Docker (PostgreSQL + Kafka 起動用)

### インフラ起動

```shell
git clone https://github.com/quarkusdroneshop/quarkusdroneshop-support.git
cd quarkusdroneshop-support
docker compose up
```

### アプリ起動

```shell
./mvnw quarkus:dev
```

dev モードでは以下の設定が適用されます:
- `POSTGRESQL_JDBC_URL` → `jdbc:postgresql://localhost:5432/droneshopdb?sslmode=disable`
- `KAFKA_BOOTSTRAP_URLS` → `localhost:9092`

## 環境変数 (本番)

| 変数名 | 説明 |
|---|---|
| `POSTGRESQL_JDBC_URL` | PostgreSQL JDBC URL |
| `POSTGRESQL_USER` | DB ユーザー名 |
| `POSTGRESQL_PASSWORD` | DB パスワード |
| `KAFKA_BOOTSTRAP_URLS` | Kafka ブローカー URL |
| `STORE_LOCATIONS` | 店舗ロケーション (例: `ATLANTA,TOKYO`) |

## OpenShift デプロイ

```shell
# Route に TLS edge termination を設定 (HTTPS アクセスに必須)
oc patch route homeoffice-backend -n quarkusdroneshop-demo \
  --type merge \
  -p '{"spec":{"tls":{"termination":"edge","insecureEdgeTerminationPolicy":"Allow"}}}'
```

## パッケージング

```shell
# JVM モード
./mvnw package

# ネイティブビルド (コンテナ内)
./mvnw package -Pnative -Dquarkus.native.container-build=true
```

## 参考

- [Quarkus](https://quarkus.io/)
- [quarkusdroneshop.github.io](https://quarkusdroneshop.github.io)
