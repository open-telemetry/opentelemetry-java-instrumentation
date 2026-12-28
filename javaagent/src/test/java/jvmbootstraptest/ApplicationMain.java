/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package jvmbootstraptest;

// stands in for an application, to check that it still runs when the agent fails to start
public final class ApplicationMain {

  public static final String RAN = "application main ran";

  @SuppressWarnings("SystemOut")
  public static void main(String[] args) {
    System.out.println(RAN);
  }

  private ApplicationMain() {}
}
