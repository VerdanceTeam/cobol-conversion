package com.cobolconversion.platforms.aws;

import com.cobolconversion.interfaces.stores.KeyedStore;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;

import java.util.Collections;
import java.util.Map;

/**
 * {@link KeyedStore} backed by a DynamoDB table.
 *
 * Each {@link #get} performs a single GetItem call against a table with a
 * String partition key. This is the cloud-native analogue of a VSAM KSDS
 * reference file: O(1) keyed lookup, scalable, and queryable outside the
 * batch job.
 *
 * The table shape is pluggable via the {@link ItemMapper}. For the state tax
 * rate example, the table has partition key {@code state_code} (S) and
 * attribute {@code rate} (N).
 *
 * @param <M> the model type returned by this store
 */
public class DynamoDbKeyedStore<M> implements KeyedStore<M> {

    /** Maps a DynamoDB item (attribute map) to a model instance. */
    @FunctionalInterface
    public interface ItemMapper<M> {
        M fromItem(Map<String, AttributeValue> item);
    }

    private final DynamoDbClient client;
    private final String         tableName;
    private final String         keyAttribute;
    private final ItemMapper<M>  mapper;

    public DynamoDbKeyedStore(DynamoDbClient client,
                              String tableName,
                              String keyAttribute,
                              ItemMapper<M> mapper) {
        this.client       = client;
        this.tableName    = tableName;
        this.keyAttribute = keyAttribute;
        this.mapper       = mapper;
    }

    @Override
    public M get(String key) {
        Map<String, AttributeValue> keyMap = Collections.singletonMap(
            keyAttribute, AttributeValue.builder().s(key).build());

        GetItemResponse resp = client.getItem(GetItemRequest.builder()
            .tableName(tableName)
            .key(keyMap)
            .build());

        return resp.hasItem() && !resp.item().isEmpty() ? mapper.fromItem(resp.item()) : null;
    }

    @Override
    public void close() {
        client.close();
    }
}
