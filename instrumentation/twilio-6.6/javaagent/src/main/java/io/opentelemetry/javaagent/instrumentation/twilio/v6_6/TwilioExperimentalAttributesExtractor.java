/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.twilio.v6_6;

import static java.util.concurrent.TimeUnit.MICROSECONDS;
import static java.util.logging.Level.FINE;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.Uninterruptibles;
import com.twilio.rest.api.v2010.account.Call;
import com.twilio.rest.api.v2010.account.Message;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.logging.Logger;
import javax.annotation.Nullable;

class TwilioExperimentalAttributesExtractor implements AttributesExtractor<String, Object> {

  private static final Logger logger =
      Logger.getLogger(TwilioExperimentalAttributesExtractor.class.getName());

  private static final ClassValue<Map<String, Method>> getters =
      new ClassValue<Map<String, Method>>() {
        @Override
        protected Map<String, Method> computeValue(Class<?> type) {
          Map<String, Method> methods = new HashMap<>();
          for (String getter : new String[] {"getSid", "getAccountSid", "getStatus"}) {
            try {
              methods.put(getter, type.getMethod(getter));
            } catch (NoSuchMethodException | SecurityException ignored) {
              // Not every generated resource type exposes all three getters.
            }
          }
          return methods;
        }
      };

  @Override
  public void onStart(AttributesBuilder attributes, Context parentContext, String s) {}

  @Override
  public void onEnd(
      AttributesBuilder attributes,
      Context context,
      String s,
      @Nullable Object result,
      @Nullable Throwable error) {
    if (result == null) {
      return;
    }

    // Unwrap ListenableFuture (if present)
    if (result instanceof ListenableFuture) {
      try {
        result = Uninterruptibles.getUninterruptibly((ListenableFuture<?>) result, 0, MICROSECONDS);
      } catch (Exception e) {
        logger.log(FINE, "Error unwrapping result", e);
      }
    }

    // Provide helpful metadata for some of the more common response types
    attributes.put("twilio.type", result.getClass().getCanonicalName());

    // Instrument the most popular resource types directly
    if (result instanceof Message) {
      Message message = (Message) result;
      attributes.put("twilio.account", message.getAccountSid());
      attributes.put("twilio.sid", message.getSid());
      Message.Status status = message.getStatus();
      if (status != null) {
        attributes.put("twilio.status", status.toString());
      }
    } else if (result instanceof Call) {
      Call call = (Call) result;
      attributes.put("twilio.account", call.getAccountSid());
      attributes.put("twilio.sid", call.getSid());
      attributes.put("twilio.parentSid", call.getParentCallSid());
      Call.Status status = call.getStatus();
      if (status != null) {
        attributes.put("twilio.status", status.toString());
      }
    } else {
      // Other generated resource types declare their own getters.
      setTagIfPresent(attributes, result, "twilio.sid", "getSid");
      setTagIfPresent(attributes, result, "twilio.account", "getAccountSid");
      setTagIfPresent(attributes, result, "twilio.status", "getStatus");
    }
  }

  private static void setTagIfPresent(
      AttributesBuilder attributes, Object result, String tag, String getter) {
    try {
      Method method = getters.get(result.getClass()).get(getter);
      if (method == null) {
        return;
      }
      Object value = method.invoke(result);

      if (value != null) {
        attributes.put(tag, value.toString());
      }

    } catch (Exception ignored) {
      // Expected that this won't work for all result types
    }
  }
}
