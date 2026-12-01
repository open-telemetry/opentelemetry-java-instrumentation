/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.batch.v3_0;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.javaagent.instrumentation.spring.batch.v3_0.runner.SpringBatchApplication;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.launch.support.SimpleJobLauncher;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

class DefaultEnablementTest {

  private static final boolean INSTRUMENTATION_ENABLED =
      Boolean.getBoolean("otel.instrumentation.spring-batch.enabled");

  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void defaultEnablement() throws Exception {
    try (AnnotationConfigApplicationContext context =
        new AnnotationConfigApplicationContext(SpringBatchApplication.class)) {
      SimpleJobLauncher launcher = new SimpleJobLauncher();
      launcher.setJobRepository(context.getBean(JobRepository.class));
      launcher.afterPropertiesSet();
      Job job = context.getBean("taskletJob", Job.class);

      testing.runWithSpan(
          "parent",
          () -> {
            JobExecution execution = launcher.run(job, new JobParameters());
            assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
          });
    }

    if (INSTRUMENTATION_ENABLED) {
      testing.waitAndAssertTraces(trace ->
          trace.hasSpansSatisfyingExactly(
              span -> span.hasName("parent"),
              span -> span.hasName("BatchJob taskletJob"),
              span -> span.hasName("BatchJob taskletJob.step"),
              span -> span.hasName("BatchJob taskletJob.step.Tasklet")));
    } else {
      testing.waitAndAssertTraces(
          trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("parent")));
    }
  }
}
