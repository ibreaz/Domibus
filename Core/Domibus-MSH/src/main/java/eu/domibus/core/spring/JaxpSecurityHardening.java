//package eu.domibus.core.spring;
//
//import eu.domibus.logging.DomibusLogger;
//import eu.domibus.logging.DomibusLoggerFactory;
//import org.springframework.context.SmartLifecycle;
//import org.springframework.stereotype.Component;
//
///**
// * Applies JAXP external-access restrictions after the Spring context finishes loading.
// *
// * Setting these as global JVM system properties in WebApplicationInitializer.onStartup()
// * breaks CXF startup: cxf-extension-jaxws.xml references spring-beans.xsd via HTTP, and
// * JAXP's access check fires before Spring's PluggableSchemaResolver can redirect the URL
// * to a local classpath resource.
// *
// * Deferring to SmartLifecycle.start() (phase MAX_VALUE = last) means Spring and CXF finish
// * loading their own schemas during context refresh without restriction, while the properties
// * are in place before the servlet container serves its first request.
// *
// * This protects CXF 3.5.x classes that create unhardened SchemaFactory / SAXParserFactory
// * instances at request time (EndpointReferenceUtils, W3CMultiSchemaFactory, XMLTypeCreator,
// * RMEndpoint, ExtendedDocumentBuilder, JAXBDataBinding) — CVE-2026-49875 workaround until
// * a CXF release with PR-3157 hardenings is available for the 3.5.x line.
// */
//@Component
//public class JaxpSecurityHardening implements SmartLifecycle {
//
//    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(JaxpSecurityHardening.class);
//
//    private volatile boolean running = false;
//
//    @Override
//    public void start() {
//        System.setProperty("javax.xml.accessExternalDTD", "");
//        System.setProperty("javax.xml.accessExternalSchema", "");
//        LOG.info("JAXP external DTD and schema access restricted (CVE-2026-49875 workaround)");
//        running = true;
//    }
//
//    @Override
//    public void stop() {
//        running = false;
//    }
//
//    @Override
//    public boolean isRunning() {
//        return running;
//    }
//
//    @Override
//    public int getPhase() {
//        return Integer.MAX_VALUE;
//    }
//
//    @Override
//    public boolean isAutoStartup() {
//        return true;
//    }
//}
