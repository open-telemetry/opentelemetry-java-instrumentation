/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal;

import static java.util.Collections.emptyMap;
import static java.util.logging.Level.FINE;
import static java.util.stream.Collectors.joining;

import io.opentelemetry.instrumentation.api.util.VirtualField;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import javax.annotation.Nullable;
import org.apache.kafka.clients.Metadata;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.Cluster;
import org.apache.kafka.common.ClusterResource;
import org.apache.kafka.common.Metric;
import org.apache.kafka.common.MetricName;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class KafkaUtil {

  private static final Logger logger = Logger.getLogger(KafkaUtil.class.getName());

  private static final String CONSUMER_GROUP = "consumer_group";
  private static final String CLIENT_ID = "client_id";

  private static final VirtualField<Consumer<?, ?>, Map<String, String>> CONSUMER_INFO =
      VirtualField.find(Consumer.class, Map.class);

  // Cached per-instance; resolved lazily after the first metadata refresh.
  private static final VirtualField<Consumer<?, ?>, KafkaClusterId> CONSUMER_CLUSTER_ID_FIELD =
      VirtualField.find(Consumer.class, KafkaClusterId.class);

  private static final VirtualField<Producer<?, ?>, KafkaClusterId> PRODUCER_CLUSTER_ID_FIELD =
      VirtualField.find(Producer.class, KafkaClusterId.class);

  // ClassValue is a thread-safe per-class cache, including for null lookup results.
  // Superclass walk needed: Kafka 3.7+ delegate classes may inherit 'metadata' from a parent.
  private static final ClassValue<Field> metadataFieldCache =
      new ClassValue<Field>() {
        @Nullable
        @Override
        protected Field computeValue(Class<?> holderClass) {
          for (Class<?> cls = holderClass; cls != null; cls = cls.getSuperclass()) {
            try {
              Field field = cls.getDeclaredField("metadata");
              field.setAccessible(true);
              return field;
            } catch (NoSuchFieldException ignored) {
              // 'metadata' not declared on this class; check superclass
            } catch (RuntimeException | LinkageError e) {
              // SecurityException from either call, InaccessibleObjectException from
              // setAccessible, or NoClassDefFoundError because getDeclaredField resolves the
              // types of every declared field. Reflection can't succeed for this class, so stop
              // walking and cache the miss.
              logReflectionFailureOnce(holderClass, e.toString());
              return null;
            }
          }
          logReflectionFailureOnce(holderClass, "no 'metadata' field found");
          return null;
        }
      };

  private static final Set<String> reflectionFailuresLogged = ConcurrentHashMap.newKeySet();

  @Nullable
  public static String getConsumerGroup(@Nullable Consumer<?, ?> consumer) {
    return getConsumerInfo(consumer).get(CONSUMER_GROUP);
  }

  @Nullable
  public static String getClientId(@Nullable Consumer<?, ?> consumer) {
    return getConsumerInfo(consumer).get(CLIENT_ID);
  }

  private static Map<String, String> getConsumerInfo(@Nullable Consumer<?, ?> consumer) {
    if (consumer == null) {
      return emptyMap();
    }
    Map<String, String> map = CONSUMER_INFO.get(consumer);
    if (map == null) {
      map = new HashMap<>();
      map.put(CONSUMER_GROUP, extractConsumerGroup(consumer));
      map.put(CLIENT_ID, extractClientId(consumer));
      CONSUMER_INFO.set(consumer, map);
    }
    return map;
  }

  @Nullable
  private static String extractConsumerGroup(Consumer<?, ?> consumer) {
    if (ConsumerGroupAccess.GET_GROUP_METADATA == null
        || ConsumerGroupAccess.GET_GROUP_ID == null) {
      return null;
    }
    try {
      Object metadata = ConsumerGroupAccess.GET_GROUP_METADATA.invoke(consumer);
      return (String) ConsumerGroupAccess.GET_GROUP_ID.invoke(metadata);
    } catch (Throwable ignored) {
      return null;
    }
  }

  @Nullable
  private static String extractClientId(Consumer<?, ?> consumer) {
    try {
      Map<MetricName, ? extends Metric> metrics = consumer.metrics();
      Iterator<MetricName> metricIterator = metrics.keySet().iterator();
      return metricIterator.hasNext() ? metricIterator.next().tags().get("client-id") : null;
    } catch (RuntimeException ignored) {
      // ExceptionHandlingTest uses a Consumer that throws exception on every method call
      return null;
    }
  }

  @Nullable
  public static String extractBootstrapServers(Producer<?, ?> producer) {
    if (!KafkaProducer.class.equals(producer.getClass())
        || ProducerConfigAccess.PRODUCER_CONFIG_FIELD == null) {
      return null;
    }
    try {
      ProducerConfig producerConfig =
          (ProducerConfig) ProducerConfigAccess.PRODUCER_CONFIG_FIELD.get(producer);
      return extractBootstrapServers(
          producerConfig.getList(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG));
    } catch (IllegalAccessException | IllegalArgumentException ignored) {
      return null;
    }
  }

  @Nullable
  public static String extractBootstrapServers(@Nullable List<String> serversConfig) {
    if (serversConfig == null) {
      return null;
    }
    return serversConfig.stream().map(Object::toString).collect(joining(","));
  }

  /** Pre-3.7: reads consumer's own {@code metadata} field; Kafka 3.7+: reads via delegate. */
  @Nullable
  public static String getClusterId(@Nullable Consumer<?, ?> consumer) {
    if (consumer == null || !(consumer instanceof KafkaConsumer)) {
      return null;
    }
    KafkaClusterId cached = CONSUMER_CLUSTER_ID_FIELD.get(consumer);
    if (cached == null) {
      return initializeClusterId(
          consumer, CONSUMER_CLUSTER_ID_FIELD, resolveMetadataHolder(consumer));
    }
    return readClusterId(cached);
  }

  @Nullable
  public static String getClusterId(@Nullable Producer<?, ?> producer) {
    if (producer == null || !(producer instanceof KafkaProducer)) {
      return null;
    }
    KafkaClusterId cached = PRODUCER_CLUSTER_ID_FIELD.get(producer);
    if (cached == null) {
      return initializeClusterId(producer, PRODUCER_CLUSTER_ID_FIELD, producer);
    }
    return readClusterId(cached);
  }

  /**
   * Caches this client's holder, publishing it before the metadata is read so a concurrent send
   * finds it rather than starting its own lookup.
   */
  // visible for testing
  @Nullable
  static <T> String initializeClusterId(
      T client, VirtualField<T, KafkaClusterId> field, @Nullable Object holder) {
    Metadata metadata = extractMetadataFromHolder(holder);
    if (metadata == null) {
      field.set(client, KafkaClusterId.UNAVAILABLE);
      return null;
    }
    KafkaClusterId created = KafkaClusterId.of(metadata);
    field.set(client, created);
    return readClusterId(created);
  }

  // visible for testing
  @Nullable
  static String readClusterId(KafkaClusterId cached) {
    String id = cached.clusterId();
    if (id != null) {
      return id;
    }
    Metadata metadata = cached.metadata();
    if (metadata == null) {
      // Reflection cannot reach this client's Metadata, which is terminal.
      return null;
    }
    // The broker has not reported a cluster id yet, so read again. A span reads at its start and
    // again at its end, and the broker's first metadata response usually lands in between, so the
    // second read is the one that finds the id. Rate limiting per client would let a neighbouring
    // span consume the allowance and drop the attribute from this one. The window closes on its
    // own: Metadata carries a cluster id from its first response onwards, so a client that is
    // emitting spans stops reaching this line almost immediately.
    id = clusterIdFromMetadata(metadata);
    if (id != null) {
      // In place, so a racing write cannot replace a resolved id with a pending one.
      cached.resolve(id);
    }
    return id;
  }

  private static Object resolveMetadataHolder(Consumer<?, ?> consumer) {
    if (ConsumerDelegateAccess.DELEGATE_FIELD == null) {
      return consumer;
    }
    try {
      Object delegate = ConsumerDelegateAccess.DELEGATE_FIELD.get(consumer);
      return delegate != null ? delegate : consumer;
    } catch (IllegalAccessException | RuntimeException ignored) {
      return consumer;
    }
  }

  @Nullable
  private static Field metadataField(Class<?> holderClass) {
    return metadataFieldCache.get(holderClass);
  }

  // visible for testing
  @Nullable
  static Metadata extractMetadataFromHolder(@Nullable Object holder) {
    if (holder == null) {
      return null;
    }
    Field field = metadataField(holder.getClass());
    if (field == null) {
      return null;
    }
    try {
      return (Metadata) field.get(holder);
    } catch (IllegalAccessException | ClassCastException e) {
      logReflectionFailureOnce(holder.getClass(), e.toString());
      return null;
    }
  }

  // visible for testing
  @Nullable
  public static String clusterIdFromMetadata(@Nullable Metadata metadata) {
    if (metadata == null) {
      return null;
    }
    try {
      Cluster cluster = metadata.fetch();
      if (cluster == null || cluster.isBootstrapConfigured()) {
        return null;
      }
      ClusterResource resource = cluster.clusterResource();
      if (resource == null) {
        return null;
      }
      String id = resource.clusterId();
      return (id != null && !id.isEmpty()) ? id : null;
    } catch (RuntimeException ignored) {
      return null;
    }
  }

  private static void logReflectionFailureOnce(Class<?> holderClass, String detail) {
    if (logger.isLoggable(FINE) && reflectionFailuresLogged.add(holderClass.getName())) {
      logger.log(
          FINE,
          "Unable to resolve Kafka cluster id from {0}: {1}. kafka.cluster.id will be"
              + " absent for this client type.",
          new Object[] {holderClass.getName(), detail});
    }
  }

  @Nullable
  public static String serializeKey(@Nullable Object key) {
    // Calling toString() does not produce useful message-key values for byte[] or ByteBuffer.
    if (key == null || key.getClass().isArray() || key instanceof ByteBuffer) {
      return null;
    }
    return key.toString();
  }

  private KafkaUtil() {}

  private static final class ConsumerGroupAccess {
    @Nullable private static final MethodHandle GET_GROUP_METADATA;
    @Nullable private static final MethodHandle GET_GROUP_ID;

    static {
      MethodHandle getGroupMetadata;
      MethodHandle getGroupId;
      try {
        Class<?> consumerGroupMetadata =
            Class.forName(
                "org.apache.kafka.clients.consumer.ConsumerGroupMetadata",
                false,
                Consumer.class.getClassLoader());

        // Older Kafka versions do not expose consumer-group metadata.
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        getGroupMetadata =
            lookup.findVirtual(
                Consumer.class, "groupMetadata", MethodType.methodType(consumerGroupMetadata));
        getGroupId =
            lookup.findVirtual(
                consumerGroupMetadata, "groupId", MethodType.methodType(String.class));
      } catch (ClassNotFoundException | IllegalAccessException | NoSuchMethodException ignored) {
        getGroupMetadata = null;
        getGroupId = null;
      }
      GET_GROUP_METADATA = getGroupMetadata;
      GET_GROUP_ID = getGroupId;
    }
  }

  private static final class ConsumerDelegateAccess {
    @Nullable private static final Field DELEGATE_FIELD;

    static {
      Field delegateField;
      try {
        delegateField = KafkaConsumer.class.getDeclaredField("delegate");
        delegateField.setAccessible(true);
      } catch (NoSuchFieldException | RuntimeException | LinkageError ignored) {
        // Pre-3.7: no delegate field. Field discovery may also resolve unavailable field types.
        delegateField = null;
      }
      DELEGATE_FIELD = delegateField;
    }
  }

  private static final class ProducerConfigAccess {
    @Nullable private static final Field PRODUCER_CONFIG_FIELD;

    static {
      Field producerConfigField;
      try {
        producerConfigField = KafkaProducer.class.getDeclaredField("producerConfig");
        producerConfigField.setAccessible(true);
      } catch (NoSuchFieldException ignored) {
        producerConfigField = null;
      }
      PRODUCER_CONFIG_FIELD = producerConfigField;
    }
  }
}
