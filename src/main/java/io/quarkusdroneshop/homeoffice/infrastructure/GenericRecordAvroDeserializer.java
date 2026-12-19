package io.quarkusdroneshop.homeoffice.infrastructure;

import io.apicurio.registry.serde.avro.AvroKafkaDeserializer;
import org.apache.avro.generic.GenericRecord;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.serialization.Deserializer;

/**
 * dataproducts の各種分析用トピック (sales-trends / lead-time / inventory-analytics) は
 * いずれも Flink 側で生成した単純な Avro レコードであり、homeoffice はフィールド値を
 * そのまま読み取って表示するだけなので、型ごとの専用クラスを作らず GenericRecord を
 * 直接 @Incoming ハンドラへ渡す共通デシリアライザとして扱う。
 */
public class GenericRecordAvroDeserializer implements Deserializer<GenericRecord> {

    private static final org.slf4j.Logger LOGGER =
            org.slf4j.LoggerFactory.getLogger(GenericRecordAvroDeserializer.class);

    private final AvroKafkaDeserializer<GenericRecord> avroDeserializer = new AvroKafkaDeserializer<>();

    @Override
    public void configure(java.util.Map<String, ?> configs, boolean isKey) {
        avroDeserializer.configure(configs, isKey);
    }

    @Override
    public GenericRecord deserialize(String topic, byte[] data) {
        if (data == null) {
            return null;
        }
        try {
            return avroDeserializer.deserialize(topic, new RecordHeaders(), data);
        } catch (RuntimeException e) {
            // 読めないレコード (スキーマ不一致・壊れたデータ・古い形式) 1 件でチャンネル全体を
            // 異常にすると、/q/health/ready が 503 になりロールアウトも失敗する。
            // 警告を残して null (= @Incoming 側で無視) として読み飛ばす。
            LOGGER.warn("Skipping undeserializable record on topic {} ({} bytes): {}", topic, data.length,
                    e.toString());
            return null;
        }
    }

    @Override
    public void close() {
        avroDeserializer.close();
    }
}
