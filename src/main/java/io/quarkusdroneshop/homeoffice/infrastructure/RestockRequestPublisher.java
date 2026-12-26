package io.quarkusdroneshop.homeoffice.infrastructure;

import io.smallrye.reactive.messaging.kafka.Record;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericRecord;
import org.eclipse.microprofile.reactive.messaging.Channel;
import org.eclipse.microprofile.reactive.messaging.Emitter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** 在庫の補充を、inventory ドメインへの依頼トピックに書く。結果は、在庫のデータプロダクトに出る。 */
@ApplicationScoped
public class RestockRequestPublisher {

    private static final Logger LOGGER = LoggerFactory.getLogger(RestockRequestPublisher.class);
    private static final int SEND_TIMEOUT_SECONDS = 10;

    private final Schema partsSchema = schema("request-parts-restock");
    private final Schema itemSchema = schema("request-inventory-restock");

    @Inject
    @Channel("parts-restock")
    Emitter<Record<String, GenericRecord>> parts;

    @Inject
    @Channel("inventory-restock")
    Emitter<Record<String, GenericRecord>> items;

    public boolean requestPart(String partId, int quantity, Integer restockSeconds) {
        GenericData.Record request = request(partsSchema, quantity);
        request.put("partId", partId);
        request.put("restockSeconds", restockSeconds);
        return send(parts, partId, request);
    }

    public boolean requestItem(String item, int quantity) {
        GenericData.Record request = request(itemSchema, quantity);
        request.put("item", item);
        return send(items, item, request);
    }

    private static GenericData.Record request(Schema schema, int quantity) {
        GenericData.Record request = new GenericData.Record(schema);
        request.put("eventId", UUID.randomUUID().toString());
        request.put("quantity", quantity);
        request.put("requestedAt", Instant.now().toEpochMilli());
        return request;
    }

    private static boolean send(Emitter<Record<String, GenericRecord>> emitter, String key, GenericRecord value) {
        try {
            emitter.send(Record.of(key, value)).toCompletableFuture().get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException | TimeoutException | RuntimeException e) {
            LOGGER.warn("補充の依頼を送れません: {}", key, e);
            return false;
        }
    }

    private static Schema schema(String name) {
        try (InputStream in = Thread.currentThread().getContextClassLoader()
                .getResourceAsStream("avro/" + name + ".avsc")) {
            return new Schema.Parser().parse(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
