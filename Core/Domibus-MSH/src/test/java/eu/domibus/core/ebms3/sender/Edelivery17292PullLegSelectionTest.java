package eu.domibus.core.ebms3.sender;

import eu.domibus.api.model.*;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.model.configuration.Configuration;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.ReceptionAwareness;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.plugin.BackendConnectorService;
import eu.domibus.core.alerts.service.EventService;
import eu.domibus.core.message.UserMessageServiceHelper;
import eu.domibus.core.message.pull.PullProcessValidator;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.common.MessageEvent;
import eu.domibus.common.NotificationType;
import eu.domibus.core.pmode.ProcessPartyExtractorProvider;
import eu.domibus.core.pmode.provider.CachingPModeProvider;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.plugin.ProcessingType;
import org.junit.Before;
import org.junit.Test;

import javax.xml.bind.JAXBContext;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Timestamp;
import java.util.HashMap;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static org.junit.Assert.*;

/**
 * EDELIVERY-17292 - PULL message associated with the wrong receptionAwareness.
 * <p>
 * The PULL half of the problem. Its PUSH counterpart is EDELIVERY-17192, covered by
 * {@link Edelivery17192PushLegSelectionTest}; the two tests share one pMode.
 * <p>
 * PR 3137 (5.1.9-HF4) filtered the pMode lookup only in {@code AbstractUserMessageSender}, i.e. only where a PUSHed
 * message is sent. Every other SENDING-side lookup still passes no processing type, so for a PULL message the leg of
 * the PUSH process is returned whenever that process happens to be declared first in the pMode.
 * <p>
 * This is what the testing team observed while trying to validate the ticket. In their domibus.log, for the pull
 * message {@code -TAXUD-PULL-MS-06ce5c23-...}, the submit-time lookup correctly reports
 * {@code [BUS-030] Leg name found [c2t_IE3Q02_pull]}, and two lookups later - the ones made by
 * {@code BackendNotificationService.isAsyncNotification} around the PAYLOAD_SUBMITTED / PAYLOAD_PROCESSED
 * notifications - the very same message reports {@code [BUS-030] Leg name found [c2t_IE3Q02]}.
 * <p>
 * Two pMode shapes show it. <b>EO2</b> declares {@code pushC2TProcessEO2} FIRST and {@code pullC2TProcessEO2}
 * second: both processes match the message metadata - the metadata of a push and of a pull message are identical
 * here - so an unfiltered lookup simply keeps the first process declared. <b>EO4</b> declares
 * {@code pushC2TProcessEO4} and no pull process at all: the push process is then the only candidate, so an
 * unfiltered lookup borrows the push leg for a message that is pulled.
 * <pre>
 *   c2t_IE3Q02       receptionAwareness         10;10;CONSTANT    &lt;- what the unfiltered lookup returns
 *   c2t_IE3Q02_pull  receptionAwarenessPullMode 1200;10;CONSTANT  &lt;- what a PULL message must resolve to
 * </pre>
 * {@link #pullMessage_notifyPayloadSubmitted_usesTheLegResolvedBySubmission()} and
 * {@link #pullMessage_notifyOfMessageStatusChange_mustUseThePullLeg()} assert the two notification paths as this
 * branch fixes them; on 5.1.9-HF3 and on 5.1.9-HF4 both resolved the push leg, PR 3137 having left these paths
 * alone. {@link #pullMessage_toEoWithoutPullProcess_resolvesNoLegAtAll()} does the same for the EO4 shape.
 * <p>
 * The other two are controls that pass either way and pin down where the fault is:
 * {@link #pullMessage_toEoWithoutPullProcess_unfilteredLookupBorrowsThePushLeg()} shows an unfiltered lookup
 * borrowing the push leg, and {@link #pullMessage_lookupFilteredOnPull_resolvesThePullLeg()} shows the same pMode
 * handing back the pull leg once the lookup is told the message is pulled - so the pMode is correct and it really is
 * the missing processing type that is at fault.
 *
 * @author Ionut Breaz
 */
public class Edelivery17292PullLegSelectionTest {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(Edelivery17292PullLegSelectionTest.class);

    private static final String PMODE_URI = "samplePModes/domibus-pmode-EDELIVERY-17192-push-pull-legs.xml";

    private static final String PUSH_LEG = "c2t_IE3Q02";
    private static final String PULL_LEG = "c2t_IE3Q02_pull";
    private static final int PULL_RETRY_TIMEOUT_MINUTES = 1200;

    private static final String TAXUD_PARTY_ID = "sti-taxud";
    private static final String AUTHORITY_TYPE = "urn:oasis:names:tc:ebcore:partyid-type:unregistered:eu-customs:auth";
    private static final String EORI_TYPE = "urn:oasis:names:tc:ebcore:partyid-type:unregistered:eu-customs:EORI";

    /** EO2 - the pMode declares pushC2TProcessEO2 BEFORE pullC2TProcessEO2. */
    private static final String EO2_PARTY_ID = "EO200000002";
    /** EO4 - the pMode declares pushC2TProcessEO4 only; there is no pull process for this EO. */
    private static final String EO4_PARTY_ID = "EO400000004";

    private static final String BACKEND_NAME = "backendWSPlugin";

    private RecordingPModeProvider pModeProvider;
    private CapturingBackendNotificationService backendNotificationService;
    private UserMessage pullUserMessage;

    @Before
    public void setUp() throws Exception {
        Configuration configuration = loadPMode();

        Map<String, Boolean> properties = new HashMap<>();
        properties.put(DOMIBUS_PARTYINFO_ROLES_VALIDATION_ENABLED, true);
        properties.put(DOMIBUS_PMODE_LEGCONFIGURATION_MPC_ENABLED, false);
        properties.put(DOMIBUS_PMODE_LEGCONFIGURATION_MPC_VALIDATION_ENABLED, false);
        properties.put(DOMIBUS_PMODE_DIAGNOSTICS_ENABLED, false);
        properties.put(DOMIBUS_PULL_DYNAMIC_INITIATOR, true);
        properties.put(DOMIBUS_PLUGIN_NOTIFICATION_ACTIVE, true);
        DomibusPropertyProvider domibusPropertyProvider = booleanPropertyProvider(properties);

        pModeProvider = new RecordingPModeProvider();
        setField(CachingPModeProvider.class, "configuration", configuration);
        setField(PModeProvider.class, "domibusPropertyProvider", domibusPropertyProvider);
        setField(CachingPModeProvider.class, "processPartyExtractorProvider", new ProcessPartyExtractorProvider());
        setField(CachingPModeProvider.class, "pullProcessValidator", new PullProcessValidator(domibusPropertyProvider));

        backendNotificationService = new CapturingBackendNotificationService(
                domibusPropertyProvider, userMessageServiceHelperReturningNoProperties(),
                backendConnectorServiceThatEnablesEverything(), doNothingEventService(), pModeProvider);

        pullUserMessage = c2tMessageTo(EO2_PARTY_ID);
    }

    /**
     * EO2 - push process declared FIRST, pull process second, and the message is a PULL message. This is the lookup
     * that produced {@code Leg name found [c2t_IE3Q02]} in the testing team's log.
     * <p>
     * The payload notifications fire during submission, before the message is persisted, so the processing type
     * cannot be recovered from a UserMessageLog. The fix passes down the leg the submission already resolved, so this
     * path performs no pMode lookup at all any more.
     * <p>
     * Before the fix this method looked the leg up with no processing type and, EO2's push process being declared
     * first, notified the backend with the push leg's asyncNotification (false) for a pulled message.
     */
    @Test
    public void pullMessage_notifyPayloadSubmitted_usesTheLegResolvedBySubmission() {
        LegConfiguration legResolvedBySubmission = pullLeg();

        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:message");
        partInfo.setMime("text/xml");

        backendNotificationService.notifyPayloadSubmitted(
                pullUserMessage, "payload.xml", partInfo, BACKEND_NAME, legResolvedBySubmission);

        LOG.info("notifyPayloadSubmitted notified with asyncNotification [{}]; leg looked up again: [{}]",
                backendNotificationService.capturedAsyncNotification,
                describe(pModeProvider.legResolvedForUserMessage));

        assertNull("The payload notification must not resolve the leg again, it is given the right one",
                pModeProvider.legResolvedForUserMessage);
        assertEquals("The backend must be notified with the asyncNotification of the pull leg",
                Boolean.TRUE, backendNotificationService.capturedAsyncNotification);
    }

    /**
     * The notifications that fire after the message is persisted do still resolve the leg, and now say how the message
     * is exchanged. EO2 declares its push process FIRST, so without that the pull message would be associated with
     * the push leg - which is what the testing team saw.
     */
    @Test
    public void pullMessage_notifyOfMessageStatusChange_mustUseThePullLeg() {
        backendNotificationService.notifyOfMessageStatusChange(pullUserMessage, pullUserMessageLog(),
                MessageStatus.ACKNOWLEDGED, new Timestamp(System.currentTimeMillis()));

        LOG.info("notifyOfMessageStatusChange resolved {} and notified with asyncNotification [{}]",
                describe(pModeProvider.legResolvedForUserMessage),
                backendNotificationService.capturedAsyncNotification);

        assertNotNull("No leg was resolved at all", pModeProvider.legResolvedForUserMessage);
        assertEquals("A PULL message must not be associated with the leg of the PUSH process - "
                        + describe(pModeProvider.legResolvedForUserMessage),
                PULL_LEG, pModeProvider.legResolvedForUserMessage.getName());
        assertEquals("A PULL message must keep the pull reception awareness - "
                        + describe(pModeProvider.legResolvedForUserMessage),
                PULL_RETRY_TIMEOUT_MINUTES, pModeProvider.legResolvedForUserMessage.getReceptionAwareness().getRetryTimeout());
        assertEquals("The backend was notified with the asyncNotification of the push leg",
                Boolean.TRUE, backendNotificationService.capturedAsyncNotification);
    }

    /**
     * EO4 - PUSH process ONLY, no pull process at all: the mirror image of the "third EO" of EDELIVERY-17192, where a
     * pushed message borrowed the pull leg because the pull process was the only one declared.
     * <p>
     * Here the push process is the only candidate, so an unfiltered lookup hands a PULL message the push leg and its
     * 10;10 reception awareness - see {@link #pullMessage_toEoWithoutPullProcess_unfilteredLookupBorrowsThePushLeg()}.
     * Once the lookup is told the message is pulled, no process matches: no leg is resolved, and the backend is
     * notified with no asyncNotification rather than with the push leg's. A pMode declaring no pull process for an EO
     * that is pulled is a pMode error, and it must surface as such instead of being papered over with push settings.
     */
    @Test
    public void pullMessage_toEoWithoutPullProcess_resolvesNoLegAtAll() {
        UserMessage messageToEo4 = c2tMessageTo(EO4_PARTY_ID);

        backendNotificationService.notifyOfMessageStatusChange(messageToEo4, pullUserMessageLog(),
                MessageStatus.ACKNOWLEDGED, new Timestamp(System.currentTimeMillis()));

        LOG.info("EO4 (no pull process): notifyOfMessageStatusChange resolved {} and notified with "
                        + "asyncNotification [{}]", describe(pModeProvider.legResolvedForUserMessage),
                backendNotificationService.capturedAsyncNotification);

        assertNull("EO4 (no pull process): a PULL message must not fall back on the leg of the PUSH process - "
                + describe(pModeProvider.legResolvedForUserMessage), pModeProvider.legResolvedForUserMessage);
        assertTrue("The backend must still be notified, so the asyncNotification below is the one it received",
                backendNotificationService.notified);
        assertNull("EO4 (no pull process): with no leg there is no asyncNotification to read, and certainly not the "
                + "push leg's", backendNotificationService.capturedAsyncNotification);
    }

    /**
     * Control case for EO4: the same message and the same pMode, looked up the way the code did before the fix - with
     * no processing type. The push leg comes back, which is exactly what a pulled message must not be given.
     */
    @Test
    public void pullMessage_toEoWithoutPullProcess_unfilteredLookupBorrowsThePushLeg() {
        LegConfiguration leg = pModeProvider.getLegConfiguration(c2tMessageTo(EO4_PARTY_ID), MSHRole.SENDING, null);

        LOG.info("EO4 (no pull process): the unfiltered lookup resolved {}", describe(leg));

        assertNotNull("EO4 (no pull process): the unfiltered lookup was expected to match the push process", leg);
        assertEquals("This is the leg a PULL message used to borrow when its EO has no pull process",
                PUSH_LEG, leg.getName());
    }

    private UserMessageLog pullUserMessageLog() {
        UserMessageLog result = new UserMessageLog();
        result.setBackend(BACKEND_NAME);
        result.setProcessingType(eu.domibus.api.model.ProcessingType.PULL);
        result.setReceived(new java.util.Date());
        MessageStatusEntity readyToPull = new MessageStatusEntity();
        readyToPull.setMessageStatus(MessageStatus.READY_TO_PULL);
        result.setMessageStatus(readyToPull);
        return result;
    }

    private LegConfiguration pullLeg() {
        for (LegConfiguration leg : pModeProvider.getConfiguration().getBusinessProcesses().getLegConfigurations()) {
            if (PULL_LEG.equals(leg.getName())) {
                return leg;
            }
        }
        throw new IllegalStateException("Leg [" + PULL_LEG + "] not found in the pMode");
    }

    /**
     * Control case: the same message, the same pMode, but the lookup is told the message is pulled. The pull leg comes
     * back, so the pMode is not the problem - the missing processing type is.
     */
    @Test
    public void pullMessage_lookupFilteredOnPull_resolvesThePullLeg() throws EbMS3Exception {
        LegConfiguration leg = pModeProvider.getLegConfiguration(
                pModeProvider.findUserMessageExchangeContext(pullUserMessage, MSHRole.SENDING, false, ProcessingType.PULL)
                        .getPmodeKey());

        LOG.info("Lookup filtered on ProcessingType.PULL resolved {}", describe(leg));

        assertEquals(PULL_LEG, leg.getName());
        assertEquals(PULL_RETRY_TIMEOUT_MINUTES, leg.getReceptionAwareness().getRetryTimeout());
        assertNotEquals("The pMode is correct: the pull leg is reachable, it is the lookup that picks the wrong one",
                PUSH_LEG, leg.getName());
    }

    /**
     * Records the leg that {@code BackendNotificationService.isAsyncNotification} received, while leaving the real
     * resolution to {@link CachingPModeProvider}.
     */
    private static class RecordingPModeProvider extends CachingPModeProvider {
        private LegConfiguration legResolvedForUserMessage;

        RecordingPModeProvider() {
            super(DomainService.DEFAULT_DOMAIN);
        }

        /**
         * The two-argument overload delegates to this one, so recording here covers both.
         */
        @Override
        public LegConfiguration getLegConfiguration(UserMessage userMessage, MSHRole role, ProcessingType processingType) {
            legResolvedForUserMessage = super.getLegConfiguration(userMessage, role, processingType);
            LOG.info("Leg resolved for a lookup with processing type [{}]: {}", processingType,
                    describeLeg(legResolvedForUserMessage));
            return legResolvedForUserMessage;
        }
    }

    /** Captures the asyncNotification the production code read off the leg it resolved. */
    private static class CapturingBackendNotificationService extends BackendNotificationService {
        private Boolean capturedAsyncNotification;
        private boolean notified;

        CapturingBackendNotificationService(DomibusPropertyProvider domibusPropertyProvider,
                                            UserMessageServiceHelper userMessageServiceHelper,
                                            BackendConnectorService backendConnectorService,
                                            EventService eventService,
                                            PModeProvider pModeProvider) {
            super((JMSManager) null, null, null, null, null, null, domibusPropertyProvider, eventService,
                    userMessageServiceHelper, null, null, null, backendConnectorService, null, pModeProvider);
        }

        @Override
        protected void notify(MessageEvent messageEvent, String backendName, NotificationType notificationType,
                              Boolean asyncNotification) {
            notified = true;
            capturedAsyncNotification = asyncNotification;
        }
    }

    private UserMessageServiceHelper userMessageServiceHelperReturningNoProperties() {
        InvocationHandler handler = new InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] args) {
                return "getProperties".equals(method.getName()) ? new HashMap<String, String>() : null;
            }
        };
        return (UserMessageServiceHelper) Proxy.newProxyInstance(UserMessageServiceHelper.class.getClassLoader(),
                new Class<?>[]{UserMessageServiceHelper.class}, handler);
    }

    private EventService doNothingEventService() {
        return (EventService) Proxy.newProxyInstance(EventService.class.getClassLoader(),
                new Class<?>[]{EventService.class}, (proxy, method, args) -> null);
    }

    private BackendConnectorService backendConnectorServiceThatEnablesEverything() {
        InvocationHandler handler = new InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] args) {
                return "isBackendConnectorEnabled".equals(method.getName()) ? Boolean.TRUE : null;
            }
        };
        return (BackendConnectorService) Proxy.newProxyInstance(BackendConnectorService.class.getClassLoader(),
                new Class<?>[]{BackendConnectorService.class}, handler);
    }

    private String describe(LegConfiguration leg) {
        return describeLeg(leg);
    }

    private static String describeLeg(LegConfiguration leg) {
        if (leg == null) {
            return "no leg";
        }
        ReceptionAwareness receptionAwareness = leg.getReceptionAwareness();
        return "leg [" + leg.getName() + "] with retry [" + receptionAwareness.getRetryTimeout() + ";"
                + receptionAwareness.getRetryCount() + ";" + receptionAwareness.getStrategy() + "]";
    }

    /**
     * The metadata of a pulled C2T message is the same as that of a pushed one: TAXUD is the sender in both cases,
     * only the processing type differs. That is precisely why the pMode lookup cannot tell them apart on its own.
     */
    private UserMessage c2tMessageTo(String eoPartyId) {
        UserMessage result = new UserMessage();
        result.setMessageId("edelivery-17292-pull-message-to-" + eoPartyId);
        result.setTestMessage(false);

        From from = new From();
        from.setFromPartyId(partyId(TAXUD_PARTY_ID, AUTHORITY_TYPE));
        from.setFromRole(partyRole("Customs"));
        To to = new To();
        to.setToPartyId(partyId(eoPartyId, EORI_TYPE));
        to.setToRole(partyRole("Trader"));
        PartyInfo partyInfo = new PartyInfo();
        partyInfo.setFrom(from);
        partyInfo.setTo(to);
        result.setPartyInfo(partyInfo);

        AgreementRefEntity agreementRef = new AgreementRefEntity();
        agreementRef.setValue("EU-ICS2-TI-V1.0");
        agreementRef.setType("ics2-interface-version");
        result.setAgreementRef(agreementRef);

        ServiceEntity service = new ServiceEntity();
        service.setValue("eu_ics2_c2t");
        service.setType("eu-customs-service-type");
        result.setService(service);

        ActionEntity action = new ActionEntity();
        action.setValue("IE3Q02");
        result.setAction(action);

        MpcEntity mpc = new MpcEntity();
        mpc.setValue("urn:fdc:ec.europa.eu:2019:eu_ics2_c2t");
        result.setMpc(mpc);

        MSHRoleEntity mshRole = new MSHRoleEntity();
        mshRole.setRole(MSHRole.SENDING);
        result.setMshRole(mshRole);

        return result;
    }

    private PartyId partyId(String value, String type) {
        PartyId partyId = new PartyId();
        partyId.setValue(value);
        partyId.setType(type);
        return partyId;
    }

    private PartyRole partyRole(String value) {
        PartyRole role = new PartyRole();
        role.setValue(value);
        return role;
    }

    private Configuration loadPMode() throws Exception {
        InputStream xmlStream = getClass().getClassLoader().getResourceAsStream(PMODE_URI);
        assertNotNull("pMode [" + PMODE_URI + "] not found on the test classpath", xmlStream);
        Configuration result = (Configuration) JAXBContext.newInstance(Configuration.class)
                .createUnmarshaller().unmarshal(xmlStream);
        Method preparePersist = result.getClass().getDeclaredMethod("preparePersist");
        preparePersist.setAccessible(true);
        preparePersist.invoke(result);
        return result;
    }

    private void setField(Class<?> declaringClass, String fieldName, Object value) throws Exception {
        Field field = declaringClass.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(pModeProvider, value);
    }

    private DomibusPropertyProvider booleanPropertyProvider(final Map<String, Boolean> properties) {
        InvocationHandler handler = new InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] args) {
                if ("getBooleanProperty".equals(method.getName()) && args != null && args.length == 1) {
                    return properties.get(args[0]);
                }
                return null;
            }
        };
        return (DomibusPropertyProvider) Proxy.newProxyInstance(DomibusPropertyProvider.class.getClassLoader(),
                new Class<?>[]{DomibusPropertyProvider.class}, handler);
    }
}
