/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.ibmmq.v9_3;

import static java.util.logging.Level.FINE;

import com.ibm.msg.client.jakarta.jms.JmsReadablePropertyContext;
import com.ibm.msg.client.jakarta.wmq.common.CommonConstants;
import io.opentelemetry.javaagent.instrumentation.ibmmq.common.IbmMqQmidSupport;
import java.util.logging.Logger;
import javax.annotation.Nullable;

public class IbmMqJakartaJmsQmid {

  private static final Logger logger = Logger.getLogger(IbmMqJakartaJmsQmid.class.getName());

  // Never cached: the resolved properties are refreshed after an automatic client reconnect, which
  // may land on a different queue manager.
  @Nullable
  public static String readQmid(Object jmsObject) {
    // Not an IBM MQ object. That is an expected negative for other JMS providers rather than
    // a failure, so this path stays silent.
    if (!isIbmMq(jmsObject)) {
      return null;
    }
    try {
      return IbmMqQmidSupport.removeTrailingPadding(
          ((JmsReadablePropertyContext) jmsObject)
              .getStringProperty(CommonConstants.WMQ_RESOLVED_QUEUE_MANAGER_ID));
    } catch (Throwable t) {
      // Unexpected, so it is logged, but enrichment stays best-effort and the failure never
      // reaches the instrumented application.
      logger.log(FINE, "Failed to read queue manager id from the JMS object", t);
      return null;
    }
  }

  public static boolean isIbmMq(@Nullable Object jmsObject) {
    return jmsObject instanceof JmsReadablePropertyContext;
  }

  private IbmMqJakartaJmsQmid() {}
}
