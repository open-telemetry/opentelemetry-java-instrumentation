# JMX Metric Insight

This subsystem provides a framework for collecting and reporting metrics provided by
[JMX](https://www.oracle.com/technical-resources/articles/javase/jmx.html) through
local [MBeans](https://docs.oracle.com/javase/tutorial/jmx/mbeans/index.html)
available within the instrumented application. The required MBeans and corresponding metrics can be described using a YAML configuration file. The individual metric configurations allow precise metric selection and identification.

The selected JMX metrics are reported using the Java Agent internal SDK. This means that they share the configuration and metric exporter with other metrics collected by the agent and are controlled by the same properties, for example `otel.metric.export.interval` or `otel.metrics.exporter`.
The OpenTelemetry resource description for the metrics reported by JMX Metric Insight will be the same as for other metrics exported by the SDK, while the instrumentation scope will be `io.opentelemetry.jmx`.

JMX metric collection is controlled by the `otel.instrumentation.jmx.enabled` instrumentation selector
and the common instrumentation enablement settings.

To control the time interval between MBean detection attempts, one can use the `otel.jmx.discovery.delay` property, which defines the number of milliseconds to elapse between the first and the next detection cycle. JMX Metric Insight may dynamically adjust the time interval between further attempts, but it guarantees that the MBean discovery will run perpetually.

## Predefined metrics

JMX is a popular metrics technology used throughout the JVM (see [runtime metrics](../runtime-telemetry/library/README.md)), application servers, third-party libraries, and applications.
JMX Metric Insight comes with a number of predefined configurations containing curated sets of JMX metrics for frequently used application servers or frameworks.

Stable predefined metrics are enabled by default, except for the JMX-based `jvm` definitions, which overlap with `runtime-telemetry`. Select unstable bundled metrics by name using `otel.jmx.metrics.unstable.included` and `otel.jmx.metrics.unstable.excluded`. No unstable bundled metrics are collected unless included or excluded patterns are configured. For example:

```bash
$ java -javaagent:path/to/opentelemetry-javaagent.jar \
     -Dotel.jmx.metrics.unstable.included=jetty.*,kafka.* \
     -Dotel.jmx.metrics.unstable.excluded=kafka.connect.* \
     ... \
     -jar myapp.jar
```

This example enables all stable metrics except the JMX-based `jvm` definitions and unstable metrics matching `jetty.*` or `kafka.*`, except those matching `kafka.connect.*`.

Matching is case-sensitive. `?` matches one character and `*` matches zero or more characters.
Excluded patterns take precedence over included patterns. Include `*` to select all unstable
bundled metrics. If only excluded patterns are configured, all other unstable bundled metrics
are selected. Empty selectors select no unstable bundled metrics.

These selectors do not affect stable bundled metrics or custom rules, even if their names match
unstable bundled metrics. The general metric include/exclude filters apply separately to all metrics.

The supported target systems are listed below.

- [activemq](library/activemq.md)
- [camel](library/camel.md)
- [jetty](library/jetty.md)
- [kafka-broker](library/kafka-broker.md)
- [kafka-connect](library/kafka-connect.md)
- [tomcat](library/tomcat.md)
- [weblogic](library/weblogic.md)
- [wildfly](library/wildfly.md)
- [hadoop](library/hadoop.md)
- [cassandra](library/cassandra.md)

The [jvm](library/jvm.md) metrics definitions are also included in the [jmx-metrics library](./library)
to allow reusing them without instrumentation. When using instrumentation, the [runtime-telemetry](../runtime-telemetry)
instrumentation is used and recommended as it provides more metrics attributes that can't be captured
through the YAML-based metric definitions.

Metric filters apply to all loaded metric definitions, including predefined targets, custom YAML
rules, and metric handlers:

```properties
otel.jmx.metrics.included=jvm.memory.*,jvm.thread.coun?
otel.jmx.metrics.excluded=jvm.memory.limit
```

Matching is case-sensitive. `?` matches one character and `*` matches zero or more characters.
All metrics are collected unless included or excluded patterns are configured. Excluded patterns
take precedence over included patterns. If only excluded patterns are configured, all other metrics
are collected.

## Configuration Files

To provide your own metric definitions, create one or more YAML configuration files, and specify their location using the `otel.jmx.config` property. Absolute or relative pathnames can be specified. For example

```bash
$ java -javaagent:path/to/opentelemetry-javaagent.jar \
     -Dotel.jmx.config=path/to/config_file.yaml,more_rules.yaml \
     ... \
     -jar myapp.jar
```

With declarative configuration, you can also embed metric definitions directly under `java.jmx.rules`:

```yaml
file_format: "1.2"
instrumentation/development:
  java:
    jmx:
      rules:
        - bean: java.lang:type=Threading
          mapping:
            ThreadCount:
              metric: app.thread.count
              type: updowncounter
              desc: The current number of threads
              unit: "1"
```

Inline rules use the same syntax as rules in configuration files and are added to any rules loaded from files.
Invalid inline rules are logged and skipped individually, so other valid inline rules are still loaded.

### Basic Syntax

Each configuration file can contain multiple entries (which we call _rules_), defining a number of metrics. Each rule must identify a set of MBeans and the name of the MBean attribute to query, along with additional information on how to report the values. Let's look at a simple example.

```yaml
---
rules:
  - bean: java.lang:type=Threading
    mapping:
      ThreadCount:
        metric: my.own.jvm.thread.count
        type: updowncounter
        desc: The current number of threads
        unit: "1"
```

MBeans are identified by unique [ObjectNames](https://docs.oracle.com/javase/8/docs/api/javax/management/ObjectName.html). In the example above, the object name `java.lang:type=Threading` identifies one of the standard JVM MBeans, which can be used to access a number of internal JVM statistics related to threads. For that MBean, we specify its attribute `ThreadCount` which reflects the number of currently active (alive) threads. The values of this attribute will be reported by a metric named `my.own.jvm.thread.count`. The declared OpenTelemetry type of the metric is declared as `updowncounter` which indicates that the value is a sum which can go up or down over time. Metric description and/or unit can also be specified.

All metrics reported by the service are backed by
[asynchronous instruments](https://opentelemetry.io/docs/reference/specification/metrics/api/#synchronous-and-asynchronous-instruments) which can be a
[Counter](https://opentelemetry.io/docs/reference/specification/metrics/api/#asynchronous-counter),
[UpDownCounter](https://opentelemetry.io/docs/reference/specification/metrics/api/#asynchronous-updowncounter), or a
[Gauge](https://opentelemetry.io/docs/reference/specification/metrics/api/#asynchronous-gauge) (the default).

To figure out what MBeans (or ObjectNames) and their attributes are available for your system, check its documentation, or use a universal MBean browsing tool, such as `jconsole`, available for every JDK version.

### Composite Types

The next example shows how the current heap size can be reported.

```yaml
---
rules:
  - bean: java.lang:type=Memory
    mapping:
      HeapMemoryUsage.used:
        metric: my.own.jvm.heap.used
        type: updowncounter
        desc: The current heap size
        unit: By
      HeapMemoryUsage.max:
        metric: my.own.jvm.heap.max
        type: updowncounter
        desc: The maximum allowed heap size
        unit: By
```

The MBean responsible for memory statistics, identified by ObjectName `java.lang:type=Memory` has an attribute named `HeapMemoryUsage`, which is of a `CompositeType`. This type represents a collection of fields with values (very much like the traditional `struct` data type). To access individual fields of the structure we use a dot which separates the MBean attribute name from the field name. The values are reported in bytes, which here we indicate by `By`. In the above example, the current heap size and the maximum allowed heap size will be reported as two metrics, named `my.own.jvm.heap.used`, and `my.own.jvm.heap.max`.

### Measurement Attributes

A more advanced example shows how to report similar metrics related to individual memory pools. A JVM can use a number of memory pools, some of them are part of the heap, and some are for JVM internal use. The number and the names of the memory pools depend on the JVM vendor, the Java version, and may even depend on the java command line options. Since the memory pools, in general, are unknown, we will use wildcard character for specifying memory pool name (in other words, we will use what is known as an ObjectName pattern).

```yaml
---
rules:
  - bean: java.lang:name=*,type=MemoryPool
    metricAttribute:
      pool: param(name)
      type: beanattr(Type)
    mapping:
      Usage.used:
        metric: my.own.jvm.memory.pool.used
        type: updowncounter
        desc: Pool memory currently used
        unit: By
      Usage.max:
        metric: my.own.jvm.memory.pool.max
        type: updowncounter
        desc: Maximum obtainable memory pool size
        unit: By
```

The ObjectName pattern will match a number of MBeans, each for a different memory pool. The number and names of available memory pools, however, will be known only at runtime. To report values for all actual memory pools using only two metrics, we use metric attributes (referenced by the configuration file as `metricAttribute` elements). The first metric attribute, named `pool` will have its value derived from the ObjectName parameter `name` - which corresponds to the memory pool name. The second metric attribute, named `type` will get its value from the corresponding MBean attribute named `Type`. The values of this attribute are strings `HEAP` or `NON_HEAP` classifying the corresponding memory pool. Here the definition of the metric attributes is shared by both metrics, but it is also possible to define them at the individual metric level.

Using the above rule, when running on HotSpot JVM for Java 11, the following combinations of metric attributes will be reported.

- {pool="Compressed Class Space", type="NON_HEAP"}
- {pool="CodeHeap 'non-profiled nmethods'", type="NON_HEAP"}
- {pool="G1 Eden Space", type="HEAP"}
- {pool="G1 Old Gen", type="HEAP"}
- {pool="CodeHeap 'profiled nmethods'", type="NON_HEAP"}
- {pool="Metaspace", type="NON_HEAP"}
- {pool="CodeHeap 'non-nmethods'", type="NON_HEAP"}
- {pool="G1 Survivor Space", type="HEAP"}

**Note**: Heap and memory pool metrics above are given just as examples. The Java Agent already reports such metrics, no additional configuration is needed from the users.

### Mapping multiple MBean attributes to the same metric

Sometimes it is desired to merge several MBean attributes into a single metric, as shown in the next example.

```yaml
---
rules:
  - bean: Catalina:type=GlobalRequestProcessor,name=*
    metricAttribute:
      handler: param(name)
    type: counter
    mapping:
      bytesReceived:
        metric: catalina.traffic
        metricAttribute:
          direction: const(in)
        desc: The number of transmitted bytes
        unit: By
      bytesSent:
        metric: catalina.traffic
        metricAttribute:
          direction: const(out)
        desc: The number of transmitted bytes
        unit: By
```

The referenced MBean has two attributes of interest, `bytesReceived`, and `bytesSent`. We want them to be reported by just one metric, but keeping the values separate by using metric attribute `direction`. This is achieved by specifying the same metric name `catalina.traffic` when mapping the MBean attributes to metrics. There will be two metric attributes provided: `handler`, which has a shared definition, and `direction`, which has its value (`in` or `out`) declared directly as constants, depending on the MBean attribute providing the metric value.

Keep in mind that when defining a metric multiple times like this, its type, unit and description must be exactly the same. Otherwise there will be complaints about attempts to redefine a metric in a non-compatible way.
The example also demonstrates that when specifying a number of MBean attribute mappings within the same rule, the metric type can be declared only once (outside of the `mapping` section).

Even when not reusing the metric name, special care also has to be taken when using ObjectName patterns (or specifying multiple ObjectNames - see the General Syntax section at the bottom of the page). Different ObjectNames matching the pattern must result in using different metric attribute values. Otherwise the same metric will be reported multiple times (using different metric values), which will likely clobber the previous values.

### Making shortcuts

While it is possible to define MBeans based metrics with fine details, sometimes it is desirable to provide the rules in compact format, minimizing the editing effort, but maintaining their efficiency and accuracy. The accepted YAML syntax allows to define some metric properties once per rule, which may lead to reduction in the amount of typing. This is especially visible if many related MBean attributes need to be covered, and is illustrated by the following example.

```yaml
---
rules:
  - bean: kafka.streams:type=stream-thread-metrics,thread-id=*
    metricAttribute:
      threadId: param(thread-id)
    prefix: my.kafka.streams.
    unit: ms
    mapping:
      commit-latency-avg:
      commit-latency-max:
      poll-latency-avg:
      poll-latency-max:
      process-latency-avg:
      process-latency-max:
      punctuate-latency-avg:
      punctuate-latency-max:
      poll-records-avg:
        unit: "1"
      poll-records-max:
        unit: "1"
  - bean: kafka.streams:type=stream-thread-metrics,thread-id=*
    metricAttribute:
      threadId: param(thread-id)
    prefix: my.kafka.streams.
    unit: /s
    type: gauge
    mapping:
      commit-rate:
      process-rate:
      task-created-rate:
      task-closed-rate:
      skipped-records-rate:
  - bean: kafka.streams:type=stream-thread-metrics,thread-id=*
    metricAttribute:
      threadId: param(thread-id)
    prefix: my.kafka.streams.totals.
    unit: "1"
    type: counter
    mapping:
      commit-total:
      poll-total:
      process-total:
      task-created-total:
      task-closed-total:
```

Because we declared metric prefix (here `my.kafka.streams.`) and did not specify actual metric names, the metric names will be generated automatically, by appending the corresponding MBean attribute name to the prefix.
Thus, the above definitions will create several metrics, named `my.kafka.streams.commit-latency-avg`, `my.kafka.streams.commit-latency-max`, and so on. For the first configuration rule, the default unit has been changed to `ms`, which remains in effect for all MBean attribute mappings listed within the rule, unless they define their own unit. Similarly, the second configuration rule defines the unit as `/s`, valid for all the rates reported.

The metric descriptions will remain undefined, unless they are provided by the queried MBeans.

### State Metrics

Some JMX attributes expose current state as a non-numeric MBean attribute, in order to capture those as metrics it is recommended to use the special `state` metric type.

This type of metric fits the [semantic conventions recommendations for state metric](https://github.com/open-telemetry/semantic-conventions/blob/main/docs/how-to-write-conventions/status-metrics.md),
using the `.status` suffix is compliant with the [naming recommendations](https://github.com/open-telemetry/semantic-conventions/blob/main/docs/how-to-write-conventions/status-metrics.md#naming).

For example, with Tomcat connector, the `Catalina:type=Connector,port=*` MBean has `stateName` (of type `String`), we can define the following rule:

```yaml
---
rules:
  - bean: Catalina:type=Connector,port=*
    mapping:
      stateName:
        type: state
        metric: tomcat.connector.status
        metricAttribute:
          port: param(port)
          tomcat.connector.state:
            ok: STARTED
            failed: [STOPPED,FAILED]
            degraded: '*'
```

For a given value of `port`, let's say `8080` This will capture the `tomcat.connector.status` metric of type `updowncounter` with value `0` or `1` and the `tomcat.connector.state` metric attribute will have a value in [`ok`,`failed`,`degraded`].
For every sample, 3 metrics will be captured for each value of `tomcat.connector.state` depending on the value of `stateName`:

When `stateName` = `STARTED`, we have:

- `tomcat.connector.status` value = `1`, attributes `port` = `8080` and `tomcat.connector.state` = `ok`
- `tomcat.connector.status` value = `0`, attributes `port` = `8080` and `tomcat.connector.state` = `failed`
- `tomcat.connector.status` value = `0`, attributes `port` = `8080` and `tomcat.connector.state` = `degraded`

When `stateName` = `STOPPED` or `FAILED`, we have:

- `tomcat.connector.status` value = `0`, attributes `port` = `8080` and `tomcat.connector.state` = `ok`
- `tomcat.connector.status` value = `1`, attributes `port` = `8080` and `tomcat.connector.state` = `failed`
- `tomcat.connector.status` value = `0`, attributes `port` = `8080` and `tomcat.connector.state` = `degraded`

For other values of `stateName`, we have:

- `tomcat.connector.status` value = `0`, attributes `port` = `8080` and `tomcat.connector.state` = `ok`
- `tomcat.connector.status` value = `0`, attributes `port` = `8080` and `tomcat.connector.state` = `failed`
- `tomcat.connector.status` value = `1`, attributes `port` = `8080` and `tomcat.connector.state` = `degraded`

Each state key can be mapped to one or more values of the MBean attribute using:

- a string literal or a string array
- a `*` character to provide default option and avoid enumerating all values, this value must be quoted in YAML

Exactly one `*` value must be present in the mapping to ensure all possible values of the MBean attribute can be mapped to a state key.

The default value indicated by `*` does not require a dedicated state key. For example, if we want to have `tomcat.connector.state` metric attribute with values `on` or `off`, we can use:

```yaml
          tomcat.connector.state:
            on: STARTED
            off: [STOPPED,FAILED,'*']
```

In the particular case where only two values are defined, we can simplify further by explicitly defining one state and rely on default for the other.

```yaml
          tomcat.connector.state:
            on: STARTED
            off: '*'
```

State metrics do not need to define `unit` nor `sourceUnit` attributes, the unit of the metric will always be `1`.

### Metric attributes modifiers

JMX attributes values may require modification or normalization in order to fit semantic conventions.

For example, with JVM memory, the `java.lang:name=*,type=MemoryPool` MBeans have `type` attribute with either `HEAP` or `NON_HEAP` value.
However, in the semantic conventions the metric attribute `jvm.memory.type` should be lower-cased to fit the `jvm.memory.used` definition, in this case we can
apply the `lowercase` metric attribute transformation as follows:

```yaml
---
rules:
  - bean: java.lang:name=*,type=MemoryPool
    mapping:
      Usage.used:
        type: updowncounter
        metric: jvm.memory.used
        unit: By
        metricAttribute:
          jvm.memory.pool.name: param(name)
          jvm.memory.type: lowercase(beanattr(Type))
```

For now, only the `lowercase` transformation is supported, other additions might be added in the future if needed.

### Unit conversions

Sometimes JMX attribute values are reported in units that are not aligned with semantic conventions.
For example, duration values are usually reported as milliseconds while semantic conventions recommend using seconds.

This issue can be solved by providing an optional `sourceUnit` metric property together with the `unit` metric property.
`sourceUnit` defines the native unit of value retrieved from JMX attribute, while `unit` defines the unit of the metric reported to the backend.
If a conversion between `sourceUnit` and `unit` is available, then it is automatically applied before reporting the metric.
If such a conversion is not available, then an error is reported during JMX metrics processing.

Currently available unit conversions:

| `sourceUnit` | `unit` |
| ------------ | ------ |
| ms           | s      |
| us           | s      |
| ns           | s      |

Example of defining unit conversion in yaml file:

```yaml
rules:
  - beans:
    - Catalina:type=GlobalRequestProcessor,name=*
    prefix: http.server.tomcat.
    mapping:
      maxTime:
        metric: maxTime
        type: gauge
        sourceUnit: ms
        unit: s
        desc: The longest request processing time
```

`sourceUnit` can also be defined on rule level (see [Making shortcuts](#making-shortcuts))

### Filtering negative values

Sometimes a negative value is returned by the MBean implementation when a metric is not available or not supported.
For example, [`OperatingSystemMXBean.getProcessCpuLoad`](<https://docs.oracle.com/javase/7/docs/jre/api/management/extension/com/sun/management/OperatingSystemMXBean.html#getProcessCpuLoad()>) can return a negative value.

In this case, it is recommended to filter out the negative values by setting the `dropNegativeValues` metric (or rule) property to `true`, it is set to `false` by default.

```yaml
rules:
  - bean: java.lang:type=OperatingSystem
    # can also be set at rule-level (with lower priority)
    dropNegativeValues: false
    mapping:
      # jvm.cpu.recent_utilization
      ProcessCpuLoad:
        metric: jvm.cpu.recent_utilization
        type: gauge
        unit: '1'
        # setting dropNegativeValues at metric level has priority over rule level.
        dropNegativeValues: true
        desc: Recent CPU utilization for the process as reported by the JVM.
```

### Aggregation over multiple MBean instances

Sometimes, multiple MBean instances are registered with distinct names and we need to capture the aggregate value over all the instances.

For example, the JVM exposes the number of GC executions in the `CollectionCount` attribute of the MBean instances returned by `java.lang:name=*,type=GarbageCollector` query,
there are multiple instances each with a distinct value for the `name` parameter.

To capture the total number of GC executions across all those instances in a single metric, we can use the following configuration
where the `name` parameter in the MBean name is NOT mapped to a metric attribute.

```yaml
  - bean: java.lang:name=*,type=GarbageCollector
    mapping:
      CollectionCount:
        metric: custom.jvm.gc.count
        unit: '{collection}'
        type: counter
        desc: JVM GC execution count
```

When two or more MBean parameters are used, it is also possible to perform a partial aggregation:

- parameters not mapped as metric attributes are discarded
- parameters mapped as metric attributes with `param(<mbeanParam>)` are preserved
- values are aggregated with mapped metric attributes

The applied aggregation depends on the metric type:

- `counter` or `updowncounter`: sum aggregation
- `gauge`: last-value aggregation

As a consequence, it is not recommended to use it for `gauge` metrics when querying more than one MBean instance as it would produce unpredictable results.

When there is only a single MBean instance, using a `gauge` metric produces the expected value, hence allowing to avoid mapping all the MBean parameters
to metric attributes.

### General Syntax

Here is the general description of the accepted configuration file syntax. The whole contents of the file is case-sensitive, with exception for `type` as described in the table below.

```yaml
---
rules:                                # start of list of configuration rules
  - bean: <OBJECTNAME>                # can contain wildcards
    metricAttribute:                  # optional metric attributes, they apply to all metrics below
      <ATTRIBUTE1>: param(<PARAM>)    # <PARAM> is used as the key to extract value from actual ObjectName
      <ATTRIBUTE2>: beanattr(<ATTR>)  # <ATTR> is used as the MBean attribute name to extract the value
      <ATTRIBUTE3>: const(<CONST>)    # <CONST> is used as a constant
    prefix: <METRIC_NAME_PREFIX>      # optional, useful for avoiding specifying metric names below
    unit: <UNIT>                      # optional, defines the default unit for the whole rule. must be defined at metric level if not set here
    type: <TYPE>                      # optional, redefines the default type for the whole rule
    dropNegativeValues: <BOOL>        # optional, redefines if negative values are dropped for the whole rule
    mapping:
      <BEANATTR1>:                    # an MBean attribute name defining the metric value
        metric: <METRIC_NAME1>        # metric name will be <METRIC_NAME_PREFIX><METRIC_NAME1>
        type: <TYPE>                  # optional, the default type is gauge
        desc: <DESCRIPTION1>          # optional
        unit: <UNIT1>                 # optional if unit is already defined on rule level (redefines it in such a case), required otherwise
        dropNegativeValues: <BOOL>    # optional, defines if negative values are dropped for the metric
        metricAttribute:              # optional, will be used in addition to the shared metric attributes above
          <ATTRIBUTE3>: const(<STR>)  # direct value for the metric attribute
      <BEANATTR2>:                    # use a.b to get access into CompositeData
        metric: <METRIC_NAME2>        # optional, the default is the MBean attribute name
        unit: <UNIT2>                 # optional if unit is already defined on rule level (redefines it in such a case), required otherwise
      <BEANATTR3>:                    # metric name will be <METRIC_NAME_PREFIX><BEANATTR3>
      <BEANATTR4>:                    # metric name will be <METRIC_NAME_PREFIX><BEANATTR4>
  - beans:                            # alternatively, if multiple object names are needed
      - <OBJECTNAME1>                 # at least one object name must be specified
      - <OBJECTNAME2>
    mapping:
      <BEANATTR5>:                    # an MBean attribute name defining the metric value
        metric: <METRIC_NAME5>        # metric name will be <METRIC_NAME5>
        type: updowncounter           # optional
      <BEANATTR6>:                    # metric name will be <BEANATTR6>
```

The following table explains the used terms with more details.

| Syntactic Element  | Description                                                                                                                                                                                                                                                                                                                                                                                                                                         |
| ------------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| OBJECTNAME         | A syntactically valid string representing an [ObjectName](https://docs.oracle.com/javase/8/docs/api/javax/management/ObjectName.html#ObjectName-java.lang.String-).                                                                                                                                                                                                                                                                                 |
| ATTRIBUTE          | Any well-formed string that can be used as a metric [attribute](https://opentelemetry.io/docs/specs/otel/common/#attribute).                                                                                                                                                                                                                                                                                                                        |
| ATTR               | A non-empty string used as a name of the MBean attribute. The MBean attribute value must be a String, otherwise the specified metric attribute will not be used.                                                                                                                                                                                                                                                                                    |
| PARAM              | A non-empty string used as a property key in the ObjectName identifying the MBean which provides the metric value. If the ObjectName does not have a property with the given key, the specified metric attribute will not be used.                                                                                                                                                                                                                  |
| METRIC_NAME_PREFIX | Any non-empty string which will be prepended to the specified metric (instrument) names.                                                                                                                                                                                                                                                                                                                                                            |
| METRIC_NAME        | Any non-empty string. The string, prefixed by the optional prefix (see above) must satisfy [instrument naming rule](https://opentelemetry.io/docs/specs/otel/metrics/api/#instrument-name-syntax).                                                                                                                                                                                                                                                  |
| TYPE               | One of `counter`, `updowncounter`, or `gauge`. The default is `gauge`. This value is case insensitive.                                                                                                                                                                                                                                                                                                                                              |
| DESCRIPTION        | Any string to be used as human-readable [description](https://opentelemetry.io/docs/reference/specification/metrics/api/#instrument-description) of the metric. If the description is not provided by the rule, an attempt will be made to extract one automatically from the corresponding MBean.                                                                                                                                                  |
| UNIT               | A string identifying the [unit](https://opentelemetry.io/docs/reference/specification/metrics/api/#instrument-unit) of measurements reported by the metric. Enclose the string in single or double quotes if using unit annotations.                                                                                                                                                                                                                |
| STR                | Any string to be used directly as the metric attribute value.                                                                                                                                                                                                                                                                                                                                                                                       |
| BEANATTR           | A non-empty string representing the MBean attribute defining the metric value. The attribute value must be a number. Special dot-notation _attributeName.itemName_ can be used to access numerical items within attributes of [CompositeType](https://docs.oracle.com/javase/8/docs/api/javax/management/openmbean/CompositeType.html). If a dot happens to be an integral part of the MBean attribute name, it must be escaped by backslash (`\`). |
| BOOL               | A boolean value, either `true` or `false`                                                                                                                                                                                                                                                                                                                                                                                                           |

## Assumptions and Limitations

This version of JMX Metric Insight has a number of limitations.

- MBean attributes with the same name but belonging to different MBeans described by a single metric rule must have the same type (long or double).
- All MBeans which are described by the specified ObjectNames in a single rule must be registered with the same MBeanServer instance.
- While MBeanServers and MBeans can be created dynamically by the application, it is assumed that they will live indefinitely. Their disappearance may not be recognized properly, and may lead to some memory leaks.

## JMX metrics definitions recommendations

The goals of pre-defined metrics-definitions are:

- to provide a set of commonly used metrics for some known target systems, hence allowing users to capture essential metrics without configuration.
- to provide a set of consistent and well-known metrics for some known target systems.
- to serve as examples for users to extend those metric definitions.

The pre-defined metrics definitions are not meant to be exhaustive and thus should focus on a limited set of essential metrics for each target system.

To contribute to pre-defined metrics definitions or extend them through custom configuration, we recommend following the following guidelines:

- align and reuse [semantic conventions metrics recommendations and definitions](https://opentelemetry.io/docs/specs/semconv/general/metrics/) when possible.
- namespace metric names and metric attributes with the target system as prefix.
- metrics measuring time should prefer to use `duration` over `time`, also the metric value should use seconds as unit (following [semantic conventions recommendations](https://opentelemetry.io/docs/specs/semconv/general/metrics/#instrument-units)), using unit conversion if needed.
- metric name should not be the prefix of another metric, for example `request.duration` and `request.duration.last` should be avoided.
- when a metric is exposed in JMX as "current value", only capture the "current value" and ignore any pre-aggregation (for example mean, min, max, ...) as it is better handled by a backend, for example
  - `threadpool.thread.count`
- when a metric is not exposed as "current value" and only exposed in JMX as aggregate values, capture those aggregate values with `.{aggregation}` suffix, examples:
  - `request.duration.mean` or `request.duration.average`: choice should ideally align with the underlying implementation (MBean attribute name) to preserve implementation semantics.
  - `request.duration.min`
  - `request.duration.max`
  - `request.duration.sum` : for the cumulative value, prefer "sum" over "total" for consistency.
  - `request.duration.last` : for the last request duration
  - For those pre-aggregated metrics:
    - if pre-aggregation is `sum`, the metric type should be `counter` as metric can be aggregated
    - otherwise, the metric type should be `gauge` as the metric can't be aggregated automatically:
      - without knowledge of the metric pre-aggregation (encoded in name), for example: min and max.
      - it will likely produce meaningless results: mean of mean, or mean across multiple instances.
- when a metric represents an upper limit of a resource, use the `.limit` suffix, for example:
  - `threadpool.thread.limit` to represent the upper limit of `threadpool.thread.count`
- when metrics represent an upper and lower bounds or a resource, use the `.limit.upper` and `.limit.lower`suffixes, for example:
  - `pool.limit.upper` to represent the upper limit of the pool size (maximum capacity)
  - `pool.limit.lower` to represent the minimum number of threads that should be kept in the pool, even if there is no load.
- when a metric represents a percentile, use the `.pXX` suffix where `XX` is the percentile value, for example:
  - `request.duration.p50` for the 50th percentile (median)
  - `request.duration.p99` for the 99th percentile
- metrics definitions should have a semantic-convention compliant registry definition in the `model` subfolder, those definitions should be verified with weaver live-check when testing with real target systems.
- metrics definitions must be split between stable and unstable metrics with the following convention:
  - `xxx.yaml` : stable metrics for `xxx` target system, where `xxx` is identifier for system
  - `xxx_unstable.yaml` : non-stable (experimental, development, ...) metrics for `xxx` target system, where `xxx` is identifier for system
  - metric promotion to stable should be done by moving definitions from `xxx_unstable.yaml` to `xxx.yaml` and updating the stability of the metrics definitions in the `model` subfolder.
