/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.hbase.client.common.v1_0;

import static io.opentelemetry.javaagent.instrumentation.hbase.client.common.v1_0.HbaseClientState.getTableName;

import java.lang.reflect.Method;
import javax.annotation.Nullable;
import org.apache.hadoop.hbase.protobuf.generated.ClientProtos;

public class HbaseClientUtil {

  @Nullable
  private static final Method unshadedGetNameMethod =
      findGetNameMethod("com.google.protobuf.Descriptors$MethodDescriptor");

  @Nullable
  private static final Method shadedGetNameMethod =
      findGetNameMethod(
          "org.apache.hadoop.hbase.shaded.com.google.protobuf.Descriptors$MethodDescriptor");

  @Nullable
  private static Method findGetNameMethod(String typeName) {
    try {
      Class<?> type = Class.forName(typeName, false, HbaseClientUtil.class.getClassLoader());
      return type.getMethod("getName");
    } catch (ClassNotFoundException | NoSuchMethodException ignored) {
      return null;
    }
  }

  @Nullable
  private static String methodDescriptorName(Object methodDescriptor) {
    try {
      Method method = unshadedGetNameMethod;
      if (method == null || !method.getDeclaringClass().isInstance(methodDescriptor)) {
        method = shadedGetNameMethod;
      }
      if (method != null && method.getDeclaringClass().isInstance(methodDescriptor)) {
        return (String) method.invoke(methodDescriptor);
      }
    } catch (ReflectiveOperationException ignored) {
      // ignored
    }
    return null;
  }

  public static HbaseRequest createRequest(Object md, Object param, @Nullable String serverTarget) {
    String operation = methodDescriptorName(md);
    Long batchSize = null;
    if (param instanceof ClientProtos.MultiRequest) {
      HbaseBatchMetadata batchMetadata =
          HbaseBatchMetadata.create((ClientProtos.MultiRequest) param);
      operation = batchMetadata.getOperation();
      batchSize = batchMetadata.getOperationBatchSize();
    }

    return HbaseRequest.create(operation, getTableName(), serverTarget, batchSize);
  }

  private HbaseClientUtil() {}
}
