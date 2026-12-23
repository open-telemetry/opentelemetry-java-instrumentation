/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package hello;

import org.apache.wicket.Page;
import org.apache.wicket.RuntimeConfigurationType;
import org.apache.wicket.core.request.mapper.CryptoMapper;
import org.apache.wicket.core.request.mapper.MountedMapper;
import org.apache.wicket.core.request.mapper.ResourceMapper;
import org.apache.wicket.protocol.http.WebApplication;

public class HelloApplication extends WebApplication {
  @Override
  public Class<? extends Page> getHomePage() {
    return HelloPage.class;
  }

  @Override
  protected void init() {
    super.init();

    mountPage("/hello", HelloPage.class);
    mountPage("/exception", ExceptionPage.class);
    mountPage("/errors/#{category}/${id}", ExceptionPage.class);
    HelloResource resource = new HelloResource();
    mountResource("/resource", resource);
    mountResource("/files/${name}", resource);

    mount(
        new CryptoMapper(
            new MountedMapper("/wrapped-errors/${id}", WrappedExceptionPage.class), this));
    mount(
        new CryptoMapper(
            new CryptoMapper(new ResourceMapper("/wrapped-files/${name}", resource), this), this));
  }

  @Override
  public RuntimeConfigurationType getConfigurationType() {
    return RuntimeConfigurationType.DEPLOYMENT;
  }

  public static class WrappedExceptionPage extends ExceptionPage {
    private static final long serialVersionUID = 1L;

    public WrappedExceptionPage() throws Exception {}
  }
}
