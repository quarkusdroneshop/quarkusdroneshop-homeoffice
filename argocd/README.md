# 品質ゲートと ArgoCD によるリリース (homeoffice-backend)

品質ゲートを通ったイメージだけを、人の承認なしで、リリースします。通らなかったときは、人が判断して、ArgoCD で Sync します。
仕組みは `quarkusdroneshop-web` と同じです (`quarkusdroneshop-web/argocd/README.md` を参照)。違うのは、candidate の隔離です。

| パス | 内容 |
|---|---|
| `deploy/base/` | 本番扱いの `homeoffice-backend` (Deployment・Service・Route)。ArgoCD が管理する |
| `deploy/candidate/` | テスト専用の `homeoffice-backend-candidate`。Pipeline が起動し、終わったら消す (ArgoCD の管理外) |
| `argocd/application.yaml` | ArgoCD の Application。自動 Sync は、設定しない |
| `argocd/rbac.yaml` | Pipeline が、Application を更新・Sync できるようにする (web と同じ内容) |

## なぜ candidate を隔離するか

`homeoffice-backend` は、本番の Kafka から 11 のトピックを読み、3 つのトピックに書き、本番の DB (`droneshop` スキーマ) を使います。
candidate をそのままつなぐと、実際のデータを二重に処理し、本番の DB と、下流 (`dataproduct-order-events`) に、誤った結果を書きます。
そのため、次のように、本番から切り離します。

1. **Kafka を読まない**: 11 の受信を、`-D` (システムプロパティ) で無効にする
2. **書き込み先を分ける**: 3 つの送信先を、使い捨てのトピック (`*-candidate`) に変える (念のため)
3. **DB を分ける**: 専用スキーマ `droneshop_candidate_homeoffice` を、Pipeline が毎回作り直す (終了時に削除)
4. **Flyway を止める**: マイグレーション V3・V4 が、本番の `droneshop` スキーマを、名前を指定して書き換えるため。candidate では、Hibernate がテーブルを作る (`drop-and-create`)

## 導入 (クラスタごとに 1 回。クラスタを変更する作業)

`quarkusdroneshop-web/argocd/README.md` の導入 (OpenShift GitOps、ラベル、`rbac.yaml`) が、済んでいること。そのうえで、

1. `oc apply -f argocd/application.yaml`
2. すでに動いている `homeoffice-backend` (`oc new-app` で作ったもの) の引き継ぎ:
   環境変数が、値の直書き (`value`) になっているため、そのままでは、ArgoCD が、ConfigMap から読む形 (`valueFrom`) に、変えられません。
   Deployment `homeoffice-backend` を 1 回だけ削除し、すぐに、Application を Sync してください (Service と Route は、そのまま引き継ぎます)。
   `homeoffice-backend` が、数十秒、止まります。

## 人が判断して Sync するとき

Application `quarkusdroneshop-homeoffice-backend` を、ArgoCD の画面で開き、注釈 `quarkusdroneshop.io/report-url` のレポートを確認してから、Sync します。
