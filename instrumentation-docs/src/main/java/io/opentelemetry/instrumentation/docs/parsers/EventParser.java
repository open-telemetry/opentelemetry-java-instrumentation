/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.docs.parsers;

import static java.util.Collections.emptyMap;

import com.fasterxml.jackson.core.JsonProcessingException;
import io.opentelemetry.instrumentation.docs.internal.EmittedEvents;
import io.opentelemetry.instrumentation.docs.internal.InstrumentationModule;
import io.opentelemetry.instrumentation.docs.internal.TelemetryAttribute;
import io.opentelemetry.instrumentation.docs.parsers.EmittedEventParser.AggregatedEvent;
import io.opentelemetry.instrumentation.docs.parsers.EmittedEventParser.EventKey;
import io.opentelemetry.instrumentation.docs.utils.FileManager;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * This class is responsible for parsing event files from the `.telemetry` directory of an
 * instrumentation module and filtering them by scope.
 */
public class EventParser {

  /**
   * Name of the event emitted by the {@code Instrumenter}'s default exception event extractor when
   * an instrumentation does not define its own domain-specific exception event (e.g. {@code
   * rpc.client.call.exception}). It describes no instrumentation-specific behavior, so it is left
   * out of the generated documentation.
   */
  private static final String GENERIC_EXCEPTION_EVENT_NAME = "exception";

  /**
   * Pull events from the `.telemetry` directory, filter them by scope, and return them keyed by the
   * `when` condition.
   *
   * @param module the instrumentation module to extract events for
   * @param fileManager the file manager to access the filesystem
   * @throws JsonProcessingException if there is an error processing the JSON from the event files
   */
  public static Map<String, List<EmittedEvents.Event>> getEvents(
      InstrumentationModule module, FileManager fileManager) throws JsonProcessingException {
    Map<String, EmittedEvents> events =
        EmittedEventParser.getEventsByScopeFromFiles(fileManager.rootDir(), module.getSrcPath());

    if (events.isEmpty()) {
      return emptyMap();
    }

    return filterEventsByScope(events, module.getScopeInfo().getName());
  }

  /**
   * Filters events by scope and aggregates attributes for each event name and severity.
   *
   * @param eventsByScope the map of events by scope
   * @param scopeName the name of the scope to filter events for
   * @return a map of filtered events by `when`
   */
  private static Map<String, List<EmittedEvents.Event>> filterEventsByScope(
      Map<String, EmittedEvents> eventsByScope, String scopeName) {

    Map<String, List<EmittedEvents.Event>> result = new HashMap<>();

    for (Map.Entry<String, EmittedEvents> entry : eventsByScope.entrySet()) {
      EmittedEvents events = entry.getValue();
      if (events == null || events.getEventsByScope() == null) {
        continue;
      }

      Map<EventKey, AggregatedEvent> eventsByKey = new HashMap<>();
      for (EmittedEvents.EventsByScope scopeEvents : events.getEventsByScope()) {
        if (!TelemetryParser.scopeIsValid(scopeEvents.getScope(), scopeName)) {
          continue;
        }
        for (EmittedEvents.Event event : scopeEvents.getEvents()) {
          if (GENERIC_EXCEPTION_EVENT_NAME.equals(event.getName())) {
            continue;
          }
          AggregatedEvent aggregated =
              eventsByKey.computeIfAbsent(EventKey.of(event), k -> new AggregatedEvent());
          addEventAttributes(event, aggregated.attributes);
        }
      }

      if (eventsByKey.isEmpty()) {
        continue;
      }

      result.put(events.getWhen(), EmittedEventParser.toEvents(eventsByKey));
    }

    return result;
  }

  private static void addEventAttributes(
      EmittedEvents.Event event, Set<TelemetryAttribute> attributes) {
    if (event.getAttributes() == null) {
      return;
    }

    for (TelemetryAttribute attr : event.getAttributes()) {
      if (!TelemetryParser.isExcludedAttribute(attr.getName())) {
        attributes.add(new TelemetryAttribute(attr.getName(), attr.getType()));
      }
    }
  }

  private EventParser() {}
}
