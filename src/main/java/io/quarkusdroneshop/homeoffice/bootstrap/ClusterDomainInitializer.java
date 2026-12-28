package io.quarkusdroneshop.homeoffice.bootstrap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.quarkus.runtime.StartupEvent;
import io.quarkusdroneshop.homeoffice.infrastructure.domain.AppSettingsEntity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.transaction.Transactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 起動時に、環境変数 CLUSTER_DOMAIN_A/B/C (デプロイ時に clusters.env から決まる)
 * の値で Cluster Settings の a/b/c-cluster ドメインを更新する。
 * クラスタは新規ビルドのたびに変わるため、DB に保存済みの古いドメインより環境変数を優先する。
 * 環境変数が未設定のキーは DB の値をそのまま残す (画面で手動編集した値は次回の再起動まで有効)。
 */
@ApplicationScoped
public class ClusterDomainInitializer {

    private static final Logger LOGGER = LoggerFactory.getLogger(ClusterDomainInitializer.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Transactional
    void onStart(@Observes StartupEvent event) {
        try {
            AppSettingsEntity e = AppSettingsEntity.load();
            ObjectNode node = (e.clusterDomains == null || e.clusterDomains.isBlank())
                ? MAPPER.createObjectNode()
                : (ObjectNode) MAPPER.readTree(e.clusterDomains);
            boolean changed = false;
            String[][] map = { {"a-cluster", "CLUSTER_DOMAIN_A"}, {"b-cluster", "CLUSTER_DOMAIN_B"}, {"c-cluster",
                    "CLUSTER_DOMAIN_C"}, {"f-cluster", "CLUSTER_DOMAIN_F"} };
            for (String[] m : map) {
                String v = System.getenv(m[1]);
                if (v != null && !v.isBlank() && !v.equals(node.path(m[0]).asText(""))) {
                    node.put(m[0], v.trim());
                    changed = true;
                }
            }
            if (changed) {
                e.clusterDomains = MAPPER.writeValueAsString(node);
                e.persist();
                LOGGER.info("Cluster Settings のドメインを環境変数 CLUSTER_DOMAIN_* で更新: {}", e.clusterDomains);
            }
        } catch (Exception ex) {
            LOGGER.warn("ClusterDomainInitializer failed: {}", ex.toString());
        }
    }
}
