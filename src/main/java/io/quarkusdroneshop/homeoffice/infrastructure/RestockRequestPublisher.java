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

/** 補充の依頼を、生産管理への依頼トピックに書く。承認か却下の結果は、応答のトピックで返る。 */
@ApplicationScoped
public class RestockRequestPublisher {

    private static final Logger LOGGER = LoggerFactory.getLogger(RestockRequestPublisher.class);
    private static final int SEND_TIMEOUT_SECONDS = 10;

    private final Schema requestSchema = schema("request-restock-order");

    @Inject
    @Channel("restock-order")
    Emitter<Record<String, GenericRecord>> orders;

    public boolean request(String requestId, String kind, String itemId, int quantity, String note,
            Instant requestedAt) {
        GenericData.Record request = new GenericData.Record(requestSchema);
        request.put("eventId", UUID.randomUUID().toString());
        request.put("requestId", requestId);
        request.put("kind", kind);
        request.put("itemId", itemId);
        request.put("quantity", quantity);
        request.put("note", note);
        request.put("requestedAt", requestedAt.toEpochMilli());
        return send(orders, requestId, request);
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
