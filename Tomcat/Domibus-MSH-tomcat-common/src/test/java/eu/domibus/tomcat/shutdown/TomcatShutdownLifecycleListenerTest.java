package eu.domibus.tomcat.shutdown;

import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.core.shutdown.DomibusShutdownCoordinator;
import org.apache.catalina.Context;
import org.apache.catalina.Engine;
import org.apache.catalina.Host;
import org.apache.catalina.Globals;
import org.apache.catalina.Lifecycle;
import org.apache.catalina.LifecycleEvent;
import org.apache.catalina.Server;
import org.apache.catalina.Service;
import org.apache.catalina.WebResourceRoot;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.mock.web.MockServletContext;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class TomcatShutdownLifecycleListenerTest {
    private final DomibusShutdownCoordinator domibusShutdownCoordinator = mock(DomibusShutdownCoordinator.class);

    private final TomcatShutdownWatchdog tomcatShutdownWatchdog = mock(TomcatShutdownWatchdog.class);

    private final Context context = mock(Context.class);

    private final TomcatShutdownLifecycleListener tomcatShutdownLifecycleListener =
            new TomcatShutdownLifecycleListener(domibusShutdownCoordinator, tomcatShutdownWatchdog);

    @Test
    void registersThroughThePublicResourcesApiAndUnregistersOnBeanDestruction() {
        MockServletContext servletContext = new MockServletContext();
        WebResourceRoot resources = mock(WebResourceRoot.class);
        Host host = mock(Host.class);
        Engine engine = mock(Engine.class);
        Service service = mock(Service.class);
        Server server = mock(Server.class);
        when(context.getParent()).thenReturn(host);
        when(host.getParent()).thenReturn(engine);
        when(engine.getService()).thenReturn(service);
        when(service.getServer()).thenReturn(server);
        when(resources.getContext()).thenReturn(context);
        servletContext.setAttribute(Globals.RESOURCES_ATTR, resources);

        tomcatShutdownLifecycleListener.setServletContext(servletContext);
        verify(context).addLifecycleListener(tomcatShutdownLifecycleListener);
        verify(service).addLifecycleListener(tomcatShutdownLifecycleListener);
        verify(server).addLifecycleListener(tomcatShutdownLifecycleListener);

        tomcatShutdownLifecycleListener.destroy();
        verify(context).removeLifecycleListener(tomcatShutdownLifecycleListener);
        verify(service).removeLifecycleListener(tomcatShutdownLifecycleListener);
        verify(server).removeLifecycleListener(tomcatShutdownLifecycleListener);
        verifyNoInteractions(tomcatShutdownWatchdog);
    }

    @Test
    void mockContextsWithoutTomcatResourcesNeedNoLifecycleRegistration() {
        MockServletContext servletContext = new MockServletContext();
        tomcatShutdownLifecycleListener.setServletContext(servletContext);
        assertDoesNotThrow(tomcatShutdownLifecycleListener::destroy);
        verifyNoInteractions(domibusShutdownCoordinator, tomcatShutdownWatchdog, context);
    }

    @Test
    void serverStopStartsShutdownPreparationBeforeTheWatchdog() {
        Server server = mock(Server.class);
        Service service = mock(Service.class);
        registerContainers(server, service);

        LifecycleEvent beforeStop = new LifecycleEvent(server, Lifecycle.BEFORE_STOP_EVENT, null);
        tomcatShutdownLifecycleListener.lifecycleEvent(beforeStop);

        InOrder order = inOrder(domibusShutdownCoordinator, tomcatShutdownWatchdog);
        order.verify(domibusShutdownCoordinator).beginShutdown();
        order.verify(tomcatShutdownWatchdog).start();
        verifyNoMoreInteractions(tomcatShutdownWatchdog, domibusShutdownCoordinator);
    }

    @Test
    void stoppingAServiceWaitsForPreparationWithoutStartingAProcessTerminationWarning() {
        Server server = mock(Server.class);
        Service service = mock(Service.class);
        registerContainers(server, service);
        when(domibusShutdownCoordinator.prepareShutdownWithinDeadline()).thenReturn(true);

        LifecycleEvent beforeStop = new LifecycleEvent(service, Lifecycle.BEFORE_STOP_EVENT, null);
        tomcatShutdownLifecycleListener.lifecycleEvent(beforeStop);

        InOrder order = inOrder(domibusShutdownCoordinator);
        order.verify(domibusShutdownCoordinator).beginShutdown();
        order.verify(domibusShutdownCoordinator).prepareShutdownWithinDeadline();
        verifyNoInteractions(tomcatShutdownWatchdog);
    }

    @Test
    void otherServerEventsDoNotStartTheWatchdog() {
        Server server = mock(Server.class);
        Service service = mock(Service.class);
        registerContainers(server, service);

        LifecycleEvent afterStart = new LifecycleEvent(server, Lifecycle.AFTER_START_EVENT, null);
        tomcatShutdownLifecycleListener.lifecycleEvent(afterStart);
        LifecycleEvent beforeDestroy = new LifecycleEvent(server, Lifecycle.BEFORE_DESTROY_EVENT, null);
        tomcatShutdownLifecycleListener.lifecycleEvent(beforeDestroy);

        verifyNoInteractions(tomcatShutdownWatchdog, domibusShutdownCoordinator);
    }

    @Test
    void repeatedSuccessfulStopsRecheckTheCoordinatorBeforeAllowingDestruction() {
        Server server = mock(Server.class);
        Service service = mock(Service.class);
        registerContainers(server, service);
        when(domibusShutdownCoordinator.prepareShutdownWithinDeadline()).thenReturn(true);

        LifecycleEvent afterStart = event(Lifecycle.AFTER_START_EVENT);
        tomcatShutdownLifecycleListener.lifecycleEvent(afterStart);
        verifyNoInteractions(domibusShutdownCoordinator);
        LifecycleEvent beforeStop = event(Lifecycle.BEFORE_STOP_EVENT);
        tomcatShutdownLifecycleListener.lifecycleEvent(beforeStop);
        LifecycleEvent repeatedBeforeStop = event(Lifecycle.BEFORE_STOP_EVENT);
        tomcatShutdownLifecycleListener.lifecycleEvent(repeatedBeforeStop);
        LifecycleEvent beforeDestroy = event(Lifecycle.BEFORE_DESTROY_EVENT);
        tomcatShutdownLifecycleListener.lifecycleEvent(beforeDestroy);

        verify(domibusShutdownCoordinator, times(2)).prepareShutdownWithinDeadline();
        verifyNoInteractions(tomcatShutdownWatchdog);
    }

    @Test
    void incompletePreparationRejectsStopAndDestroyWithoutRetrying() {
        Server server = mock(Server.class);
        Service service = mock(Service.class);
        registerContainers(server, service);
        when(domibusShutdownCoordinator.prepareShutdownWithinDeadline()).thenReturn(false);

        assertThrows(DomibusCoreException.class, () -> {
            LifecycleEvent beforeStop = event(Lifecycle.BEFORE_STOP_EVENT);
            tomcatShutdownLifecycleListener.lifecycleEvent(beforeStop);
        });
        assertThrows(DomibusCoreException.class, () -> {
            LifecycleEvent beforeStop = event(Lifecycle.BEFORE_STOP_EVENT);
            tomcatShutdownLifecycleListener.lifecycleEvent(beforeStop);
        });
        assertThrows(DomibusCoreException.class, () -> {
            LifecycleEvent beforeDestroy = event(Lifecycle.BEFORE_DESTROY_EVENT);
            tomcatShutdownLifecycleListener.lifecycleEvent(beforeDestroy);
        });

        verify(domibusShutdownCoordinator, times(1)).prepareShutdownWithinDeadline();
        verifyNoInteractions(tomcatShutdownWatchdog);
    }

    @Test
    void expiredPreparationOnRepeatedStopRejectsFurtherStopAndDestroy() {
        Server server = mock(Server.class);
        Service service = mock(Service.class);
        registerContainers(server, service);
        when(domibusShutdownCoordinator.prepareShutdownWithinDeadline()).thenReturn(true, false);
        LifecycleEvent beforeStop = event(Lifecycle.BEFORE_STOP_EVENT);
        LifecycleEvent beforeDestroy = event(Lifecycle.BEFORE_DESTROY_EVENT);

        assertDoesNotThrow(() -> tomcatShutdownLifecycleListener.lifecycleEvent(beforeStop));
        assertThrows(DomibusCoreException.class, () -> tomcatShutdownLifecycleListener.lifecycleEvent(beforeStop));
        assertThrows(DomibusCoreException.class, () -> tomcatShutdownLifecycleListener.lifecycleEvent(beforeStop));
        assertThrows(DomibusCoreException.class, () -> tomcatShutdownLifecycleListener.lifecycleEvent(beforeDestroy));

        verify(domibusShutdownCoordinator, times(2)).prepareShutdownWithinDeadline();
        verifyNoInteractions(tomcatShutdownWatchdog);
    }

    @Test
    void preparationExceptionRejectsLaterStopAndDestroyWithoutRetrying() {
        Server server = mock(Server.class);
        Service service = mock(Service.class);
        registerContainers(server, service);
        DomibusCoreException preparationFailure = new DomibusCoreException("Cannot prepare shutdown");
        when(domibusShutdownCoordinator.prepareShutdownWithinDeadline()).thenThrow(preparationFailure);
        LifecycleEvent beforeStop = event(Lifecycle.BEFORE_STOP_EVENT);
        LifecycleEvent beforeDestroy = event(Lifecycle.BEFORE_DESTROY_EVENT);

        DomibusCoreException actual = assertThrows(DomibusCoreException.class,
                () -> tomcatShutdownLifecycleListener.lifecycleEvent(beforeStop));

        assertSame(preparationFailure, actual);
        assertThrows(DomibusCoreException.class, () -> tomcatShutdownLifecycleListener.lifecycleEvent(beforeStop));
        assertThrows(DomibusCoreException.class, () -> tomcatShutdownLifecycleListener.lifecycleEvent(beforeDestroy));
        verify(domibusShutdownCoordinator, times(1)).prepareShutdownWithinDeadline();
        verifyNoInteractions(tomcatShutdownWatchdog);
    }

    @Test
    void destructionAfterPartialStartupDoesNotStartShutdownPreparation() {
        Server server = mock(Server.class);
        Service service = mock(Service.class);
        registerContainers(server, service);
        LifecycleEvent beforeDestroy = event(Lifecycle.BEFORE_DESTROY_EVENT);
        tomcatShutdownLifecycleListener.lifecycleEvent(beforeDestroy);
        verifyNoInteractions(domibusShutdownCoordinator, tomcatShutdownWatchdog);
    }

    private void registerContainers(Server server, Service service) {
        MockServletContext servletContext = new MockServletContext();
        WebResourceRoot resources = mock(WebResourceRoot.class);
        Engine engine = mock(Engine.class);
        when(context.getParent()).thenReturn(engine);
        when(engine.getService()).thenReturn(service);
        when(service.getServer()).thenReturn(server);
        when(resources.getContext()).thenReturn(context);
        servletContext.setAttribute(Globals.RESOURCES_ATTR, resources);
        tomcatShutdownLifecycleListener.setServletContext(servletContext);
    }

    private LifecycleEvent event(String type) {
        return new LifecycleEvent(context, type, null);
    }
}
