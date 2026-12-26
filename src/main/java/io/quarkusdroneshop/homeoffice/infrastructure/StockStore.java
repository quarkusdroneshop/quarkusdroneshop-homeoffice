package io.quarkusdroneshop.homeoffice.infrastructure;

import io.quarkusdroneshop.homeoffice.viewmodels.InventoryLevel;
import io.quarkusdroneshop.homeoffice.viewmodels.PartStockLevel;
import io.smallrye.reactive.messaging.annotations.Blocking;
import jakarta.enterprise.context.ApplicationScoped;
import org.apache.avro.generic.GenericRecord;
import org.eclipse.microprofile.reactive.messaging.Incoming;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 在庫の参照。inventory ドメインのデータプロダクトを読み、品目ごとの最新の値を持つ。
 * どちらのトピックも compact で、起動のたびに先頭から読む。
 */
@ApplicationScoped
public class StockStore {

    private final Map<String, InventoryLevel> items = new ConcurrentHashMap<>();
    private final Map<String, PartStockLevel> parts = new ConcurrentHashMap<>();

    @Incoming("component-stock")
    @Blocking
    public void onComponentStock(final GenericRecord record) {
        if (record == null || record.get("item") == null || record.get("quantity") == null) {
            return;
        }
        putItem(record.get("item").toString(), ((Number) record.get("quantity")).intValue());
    }

    @Incoming("parts-stock")
    @Blocking
    public void onPartsStock(final GenericRecord record) {
        if (record == null || record.get("partId") == null || record.get("quantity") == null
                || record.get("restockSeconds") == null) {
            return;
        }
        put(new PartStockLevel(record.get("partId").toString(), ((Number) record.get("quantity")).intValue(),
                ((Number) record.get("restockSeconds")).intValue()));
    }

    void putItem(String item, int quantity) {
        items.put(item, new InventoryLevel(item, quantity));
    }

    void put(PartStockLevel level) {
        parts.put(level.partId, level);
    }

    public List<InventoryLevel> items() {
        return items.values().stream().sorted(Comparator.comparing((InventoryLevel l) -> l.item)).toList();
    }

    public List<PartStockLevel> parts() {
        return parts.values().stream().sorted(Comparator.comparing((PartStockLevel l) -> l.partId)).toList();
    }
}
