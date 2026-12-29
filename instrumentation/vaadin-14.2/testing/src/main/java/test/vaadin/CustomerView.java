/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package test.vaadin;

import com.vaadin.flow.router.BeforeEvent;
import com.vaadin.flow.router.HasUrlParameter;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.router.RouteAlias;

@Route("customers")
@RouteAlias("clients")
public class CustomerView extends MainView implements HasUrlParameter<String> {
  private static final long serialVersionUID = 1L;

  @Override
  public void setParameter(BeforeEvent event, String customerId) {}
}
