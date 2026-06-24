package eu.domibus.core.spring;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/**
 * Applies JAXP external-access restrictions after the Spring context finishes loading.
 *
 * Setting these as global JVM system properties in WebApplicationInitializer.onStartup()
 * breaks CXF startup: cxf-extension-jaxws.xml references spring-beans.xsd via HTTP, and
 * JAXP's access check fires before Spring's PluggableSchemaResolver can redirect the URL
 * to a local classpath resource.
 *
 * Deferring to SmartLifecycle.start() (phase MAX_VALUE = last) means Spring and CXF finish
 * loading their own schemas during context refresh without restriction, while the properties
 * are in place before the servlet container serves its first request.
 *
 * This protects CXF 3.5.x classes that create unhardened SchemaFactory / SAXParserFactory
 * instances at request time (EndpointReferenceUtils, W3CMultiSchemaFactory, XMLTypeCreator,
 * RMEndpoint, ExtendedDocumentBuilder, JAXBDataBinding) — CVE-2026-49875 workaround until
 * a CXF release with PR-3157 hardenings is available for the 3.5.x line.
 *
 * stop() restores the previous property values so that integration tests which load multiple
 * Spring contexts in the same JVM do not see the restrictions bleed across context boundaries.
 *
 * !!! TO BE REMOVED when Domibus is upgraded to a CXF version that hardens its own factories.
 *
 */
@Component
public class JaxpSecurityHardening implements SmartLifecycle {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(JaxpSecurityHardening.class);

    private volatile boolean running = false;
    private String previousExternalDTD;
    private String previousExternalSchema;

    @Override
    public void start() {
        previousExternalDTD = System.getProperty("javax.xml.accessExternalDTD");
        previousExternalSchema = System.getProperty("javax.xml.accessExternalSchema");
        System.setProperty("javax.xml.accessExternalDTD", "");
        System.setProperty("javax.xml.accessExternalSchema", "");
        LOG.info("JAXP external DTD and schema access restricted (CVE-2026-49875 workaround)");
        running = true;
    }

    /**
     * stop() is only called during graceful shutdown when the properties no longer matter. Needed in order not to break DistributedCache tests
     **/
    @Override
    public void stop() {
        restoreProperty("javax.xml.accessExternalDTD", previousExternalDTD);
        restoreProperty("javax.xml.accessExternalSchema", previousExternalSchema);
        running = false;
    }

    private void restoreProperty(String key, String previousValue) {
        if (previousValue != null) {
            System.setProperty(key, previousValue);
        } else {
            System.clearProperty(key);
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        return Integer.MAX_VALUE;
    }

    @Override
    public boolean isAutoStartup() {
        return true;
    }
}
