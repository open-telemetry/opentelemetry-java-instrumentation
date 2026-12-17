# Instrumentation for Java Servlets

When Servlet instrumentation observes a request principal, javaagent capture of its name as
`user.name` is disabled by default. Enable it with
`otel.instrumentation.common.capture-user-name=true`.

## Settings

| System property                                                                       | Type    | Default                                                            | Description                                                                                                                                                                                                                                                                                                             |
| ------------------------------------------------------------------------------------- | ------- | ------------------------------------------------------------------ | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `otel.instrumentation.servlet.experimental-span-attributes`                           | Boolean | `false`                                                            | Enable the capture of experimental span attributes.                                                                                                                                                                                                                                                                     |
| `otel.instrumentation.servlet.experimental.request-parameters.included`               | List    | Empty                                                              | Case-sensitive request parameter name patterns to capture. `?` matches one character and `*` matches zero or more characters. No request parameters are captured unless included or excluded patterns are configured. `*` captures all request parameters.                                                              |
| `otel.instrumentation.servlet.experimental.request-parameters.excluded`               | List    | Empty                                                              | Case-sensitive request parameter name patterns to exclude. Excluded patterns take precedence over included patterns. If only excluded patterns are configured, all other request parameters are captured, which may expose sensitive information.                                                                       |
| `otel.instrumentation.servlet.experimental.capture-request-parameters`                | List    | Empty                                                              | Deprecated include-only alias for `otel.instrumentation.servlet.experimental.request-parameters.included`. It does not support glob patterns: an entry containing `*` or `?` is ignored with a warning, and every other entry is matched as a literal request parameter name. May be removed in the next minor release. |
| `otel.instrumentation.servlet.experimental.trace-id-request-attribute.enabled`        | Boolean | `false`                                                            | Enable adding `trace_id` and `span_id` as request attributes.                                                                                                                                                                                                                                                           |
| `otel.instrumentation.servlet.experimental.capture-request-body.enabled`              | Boolean | `false`                                                            | Enable capturing the request body, as read by the application, in the `http.request.body.content` span attribute. Only supported for Servlet 5.x. The request body may contain sensitive information.                                                                                                                   |
| `otel.instrumentation.servlet.experimental.capture-request-body.max-size`             | Int     | `1024`                                                             | Maximum number of request body bytes to capture. A value `<= 0` is invalid and the default is used.                                                                                                                                                                                                                     |
| `otel.instrumentation.servlet.experimental.capture-request-body.media-types.included` | List    | `text/*`, `*/json`, `*+json`, `*/xml`, `*+xml`, `*/yaml`, `*+yaml` | Case-insensitive patterns for the media types of the request bodies to capture. The media type is the part of the `Content-Type` header before the first `;`. `?` matches one character and `*` matches zero or more characters. Excluded patterns take precedence over included patterns.                              |
| `otel.instrumentation.servlet.experimental.capture-request-body.media-types.excluded` | List    | Empty                                                              | Case-insensitive patterns for the media types of the request bodies to never capture, even if they match an included pattern. Requests with a `multipart/*` media type are never captured.                                                                                                                              |

Captured parameter names retain their original casing in `servlet.request.parameter.<name>` attribute keys. For example, `userId` produces `servlet.request.parameter.userId`.

### Request body capture (experimental)

Request body capture is experimental: the `capture-request-body.*` settings, the
`http.request.body.content` span attribute and the behavior described here may change or be
removed in any release. It is only supported for Servlet 5.x (`jakarta.servlet`).

The request body is captured only when `capture-request-body.enabled` is `true`, the span is recording and the request `Content-Type` matches the media type patterns. A request without a `Content-Type` header is not captured. The default `media-types.included` patterns apply only when neither `media-types.included` nor `media-types.excluded` is configured. Configuring only `media-types.excluded` captures every media type except the excluded ones, which may include binary content. Request bodies with a `multipart/*` media type are never captured, whatever the configuration. Form data (`application/x-www-form-urlencoded`) is not captured by default.

What is captured:

- Only the bytes that the application reads through `getInputStream()` on the request passed to the servlet or filter, or on the request passed to `startAsync(request, response)`. Unread bytes are not captured.
- At most `capture-request-body.max-size` bytes. A larger body is truncated without any indication.
- The bytes are decoded with the character encoding of the request as seen by the application (including `setCharacterEncoding`), then with the `Content-Type` charset, then as UTF-8. Decoding stops at the first invalid byte sequence and keeps the text decoded so far. The attribute is not set when nothing can be decoded.
- When the request is handled asynchronously, the bytes read by another thread are captured until the request completes. With Jetty 12, a body read after the servlet returns is decoded with the `Content-Type` charset, ignoring `setCharacterEncoding`.

Known limitations:

- A body read through `getReader()` is not captured.
- A body read through a request obtained from the container with the no-argument `startAsync().getRequest()` or `getAsyncContext().getRequest()` is not captured.
- Only the first input stream is captured. A body read again through another stream, for example one that a filter or framework replays, is not recorded twice.
- A body that the container reads itself, for example through `getParameter()` or `getParts()`, is not captured.
- A request with a `Content-Encoding` other than `identity` is not captured.
- An input stream that supports `mark` and `reset`, for example one provided by a filter that caches the body, is not captured.
- With Undertow, the body of a request handled asynchronously is not captured.
- A request that reads its body buffers up to `capture-request-body.max-size` bytes in memory, in addition to the bytes read by the application.

### A word about version

We support Servlet API starting from version 2.2.
But various instrumentations apply to different versions of the API.

They are divided into the following sub-modules:

- `servlet-common` contains shared code for both `javax.servlet` and `jakarta.servlet` packages.
- Version-specific modules contain the version-specific instrumentations and request/response
  accessor.
  - `servlet-common-javax` contains instrumentations common for Servlet API versions `[2.2, 5)`
  - `servlet-2.2` contains instrumentation for Servlet API versions `[2.2, 3)`
  - `servlet-3.0` contains instrumentation for Servlet API versions `[3.0, 5)`
  - `servlet-5.0` contains instrumentation for Servlet API versions `[5,)`

### Implementation details

In order to fully understand how java servlet instrumentation work,
let us first take a look at the following stacktrace from Spring PetClinic application.
Unimportant frames are redacted, points of interests are highlighted and discussed below.

<pre>
<b>at org.springframework.samples.petclinic.owner.OwnerController.initCreationForm(OwnerController.java:60)</b>
...
at org.springframework.web.servlet.mvc.method.AbstractHandlerMethodAdapter.handle(AbstractHandlerMethodAdapter.java:87)
at org.springframework.web.servlet.DispatcherServlet.doDispatch(DispatcherServlet.java:1040)
<b>at org.springframework.web.servlet.DispatcherServlet.doService(DispatcherServlet.java:943)</b>
at org.springframework.web.servlet.FrameworkServlet.processRequest(FrameworkServlet.java:1006)
<b>at org.springframework.web.servlet.FrameworkServlet.doGet(FrameworkServlet.java:898)</b>
<b>at javax.servlet.http.HttpServlet.service(HttpServlet.java:634)</b>
<b>at org.springframework.web.servlet.FrameworkServlet.service(FrameworkServlet.java:883)</b>
<b>at javax.servlet.http.HttpServlet.service(HttpServlet.java:741)</b>
...
<b>at org.springframework.web.filter.OncePerRequestFilter.doFilter(OncePerRequestFilter.java:119)</b>
...
at org.apache.tomcat.util.net.SocketProcessorBase.run(SocketProcessorBase.java:49)
at java.base/java.util.concurrent.ThreadPoolExecutor.runWorker(ThreadPoolExecutor.java:1128)
at java.base/java.util.concurrent.ThreadPoolExecutor$Worker.run(ThreadPoolExecutor.java:628)
at org.apache.tomcat.util.threads.TaskThread$WrappingRunnable.run(TaskThread.java:61)
at java.base/java.lang.Thread.run(Thread.java:834)
</pre>

Everything starts when HTTP request processing reaches the first class from Servlet specification.
In the example above this is the
`OncePerRequestFilter.doFilter(ServletRequest, ServletResponse, FilterChain)` method.
Let us call this first servlet specific method an "entry point".
This is the main target for `Servlet3Instrumentation` and `Servlet2Instrumentation`:

`public void javax.servlet.Filter#doFilter(ServletRequest, ServletResponse, FilterChain)`

`public void javax.servlet.http.HttpServlet#service(ServletRequest, ServletResponse)`.

These instrumentations are located in separate submodules `servlet-3.0`, `servlet-2.2` and `servlet-5.0`,
because they and corresponding tests depend on different versions of the servlet specification.

At last, request processing may reach the specific framework that your application uses.
In this case Spring MVC and `OwnerController.initCreationForm`.

If all instrumentations are enabled, then a new span will be created for every highlighted frame.
All spans from Servlet API will have `kind=SERVER` and name based on request method, such as `HTTP GET`,
or servlet/filter mapping corresponding to the requested path, such as `/foo/bar/*`.
Span created by Spring MVC instrumentation will have `kind=INTERNAL` and named `OwnerController.initCreationForm`.

The state described above has one significant problem.
Observability backends usually aggregate traces based on their root spans.
This means that for applications with a single controller Servlet that services all requests ALL
traces from that application will be grouped together because their root spans will all have the same
named based on common entry point.
In order to alleviate this problem, instrumentations for specific frameworks, such as Spring MVC here,
_update_ name of the span corresponding to the entry point.
Each framework instrumentation can decide what is the best span name based on framework implementation details.
Of course, still adhering to OpenTelemetry
[semantic conventions](https://github.com/open-telemetry/semantic-conventions/blob/main/docs/http/http-spans.md#http-server).

### Additional instrumentations

`HttpServletResponseInstrumentation` instruments `javax.servlet.http.HttpServletResponse.sendError`
and `javax.servlet.http.HttpServletResponse.sendRedirect` methods to create new `INTERNAL` spans
around their invocations.
