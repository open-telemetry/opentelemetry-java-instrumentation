/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package test.vaadin;

import static java.util.Objects.requireNonNull;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.router.AfterNavigationEvent;
import com.vaadin.flow.router.AfterNavigationObserver;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.router.RouteConfiguration;
import com.vaadin.flow.server.SessionRouteRegistry;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.server.WrappedSession;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;

@Route("restore-session-routes")
public class RestoreSessionRoutesView extends Div implements AfterNavigationObserver {

  private static final long serialVersionUID = 1L;

  @Override
  public void afterNavigation(AfterNavigationEvent event) {
    VaadinSession current = requireNonNull(VaadinSession.getCurrent());
    WrappedSession httpSession = current.getSession();
    VaadinSession session = new VaadinSession(current.getService());
    session.refreshTransients(httpSession, current.getService());
    RouteConfiguration routes =
        RouteConfiguration.forRegistry(SessionRouteRegistry.getSessionRegistry(session));
    routes.setRoute("session-customers/:id", OtherView.class);
    routes.setRoute("session-clients/:id", OtherView.class);

    VaadinSession restored = roundTrip(session);
    restored.refreshTransients(httpSession, current.getService());
    restored.setConfiguration(current.getConfiguration());
    restored.setBrowser(current.getBrowser());
    restored.setLocale(current.getLocale());
    for (String name : httpSession.getAttributeNames()) {
      if (httpSession.getAttribute(name) == current) {
        httpSession.setAttribute(name, restored);
        return;
      }
    }
    throw new IllegalStateException("Vaadin session not found in the HTTP session");
  }

  private static VaadinSession roundTrip(VaadinSession session) {
    try {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      try (ObjectOutputStream stream = new ObjectOutputStream(bytes)) {
        stream.writeObject(session);
      }
      try (ObjectInputStream stream =
          new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
        return (VaadinSession) stream.readObject();
      }
    } catch (IOException | ClassNotFoundException e) {
      throw new IllegalStateException("Could not restore the Vaadin session", e);
    }
  }
}
