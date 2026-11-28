/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jmx.internal.engine;

import static java.util.Collections.unmodifiableList;
import static java.util.Collections.unmodifiableSet;
import static java.util.stream.Collectors.toSet;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A class providing a complete definition on how to create an OpenTelemetry metric out of the JMX
 * system: how to extract values from MBeans and how to model, name and decorate them with
 * attributes using OpenTelemetry Metric API. Objects of this class are immutable.
 *
 * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
 * at any time.
 */

// Example: The rule described by the following YAML definition
//
//  - bean: java.lang:name=*,type=MemoryPool
//    metricAttribute:
//      pool: param(name)
//      type: beanattr(Type)
//    mapping:
//      Usage.used:
//        metric: my.own.jvm.memory.pool.used
//        type: updowncounter
//        desc: Pool memory currently used
//        unit: By
//      Usage.max:
//        metric: my.own.jvm.memory.pool.max
//        type: updowncounter
//        desc: Maximum obtainable memory pool size
//        unit: By
//
// can be created using the following snippet:
//
//  MetricAttribute poolAttribute =
//      new MetricAttribute("pool", MetricAttributeExtractor.fromObjectNameParameter("name"));
//  MetricAttribute typeAttribute =
//      new MetricAttribute("type", MetricAttributeExtractor.fromBeanAttribute("Type"));
//
//  MetricInfo poolUsedInfo =
//      new MetricInfo(
//          "my.own.jvm.memory.pool.used",
//          "Pool memory currently used",
//          null,
//          "By",
//          MetricInfo.Type.UPDOWNCOUNTER);
//  MetricInfo poolLimitInfo =
//      new MetricInfo(
//          "my.own.jvm.memory.pool.limit",
//          "Maximum obtainable memory pool size",
//          null,
//          "By",
//          MetricInfo.Type.UPDOWNCOUNTER);
//
//  MetricExtractor usageUsedExtractor =
//      new MetricExtractor(
//          new BeanAttributeExtractor("Usage", "used"),
//          poolUsedInfo,
//          poolAttribute,
//          typeAttribute);
//  MetricExtractor usageMaxExtractor =
//      new MetricExtractor(
//          new BeanAttributeExtractor("Usage", "max"),
//          poolLimitInfo,
//          poolAttribute,
//          typeAttribute);
//
//  MetricDef def =
//      new MetricDef(
//          new BeanGroup(null, new ObjectName("java.lang:name=*,type=MemoryPool")),
//          usageUsedExtractor,
//          usageMaxExtractor);

public class MetricDef {

  // Describes the MBeans to use
  private final BeanGroup beans;
  // Describes how to get the metric values and their attributes, and how to report them
  private final List<MetricExtractor> metricExtractors;
  private final List<MetricHandlerHolder> handlers;

  /**
   * Constructor for MetricDef.
   *
   * @param beans description of MBeans required to obtain metric values
   * @param metricExtractors description of how to extract metric values; if more than one
   *     MetricExtractor is provided, they should use unique metric names or unique metric
   *     attributes
   */
  public MetricDef(
      BeanGroup beans, List<MetricExtractor> metricExtractors, List<MetricHandlerHolder> handlers) {
    this.beans = beans;
    this.metricExtractors = unmodifiableList(metricExtractors);
    this.handlers = unmodifiableList(handlers);
  }

  BeanGroup getBeanGroup() {
    return beans;
  }

  List<MetricExtractor> getMetricExtractors() {
    return metricExtractors;
  }

  List<MetricHandlerHolder> getHandlers() {
    return handlers;
  }

  /**
   * Get metric names included in this MetricDef, does not include metrics from handlers.
   *
   * @return metric names.
   */
  public Set<String> getMetricNames() {
    Set<String> metricNames = new HashSet<>();
    for (MetricExtractor extractor : metricExtractors) {
      metricNames.add(extractor.getInfo().getMetricName());
    }
    return unmodifiableSet(metricNames);
  }

  /**
   * Get handler names included in this MetricDef.
   *
   * @return handler names.
   */
  public Set<String> getHandlerNames() {
    return unmodifiableSet(
        handlers.stream().map(MetricHandlerHolder::getHandlerName).collect(toSet()));
  }
}
