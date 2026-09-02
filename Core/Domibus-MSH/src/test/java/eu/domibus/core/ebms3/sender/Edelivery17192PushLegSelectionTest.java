package eu.domibus.core.ebms3.sender;

import eu.domibus.api.model.*;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.model.configuration.Configuration;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.ReceptionAwareness;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.ws.policy.PolicyService;
import eu.domibus.core.exception.ConfigurationException;
import eu.domibus.core.message.pull.PullProcessValidator;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.core.message.reliability.ReliabilityDTO;
import eu.domibus.core.message.reliability.ReliabilityService;
import eu.domibus.core.pmode.ProcessPartyExtractorProvider;
import eu.domibus.core.pmode.provider.CachingPModeProvider;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.junit.Before;
import org.junit.Test;

import javax.xml.bind.JAXBContext;
import javax.xml.soap.SOAPMessage;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static org.junit.Assert.*;

/**
 * EDELIVERY-17192 - [CCNEB]-[INC05277837] - Message associated with wrong reception awareness.
 * <p>
 * The PUSH half of the problem. Its PULL counterpart is EDELIVERY-17292, covered by
 * {@link Edelivery17292PullLegSelectionTest}; the two tests share one pMode.
 * <p>
 * Reproduces the ticket on 5.1.9-HF3 and shows it fixed on 5.1.9-HF4. The two branches differ, in this code path,
 * only by the pMode lookup in {@link AbstractUserMessageSender#sendMessage}:
 * <pre>
 *   HF3: pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING)
 *   HF4: pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, false, ProcessingType.PUSH)
 * </pre>
 * The test drives the real {@code sendMessage} with the real {@link CachingPModeProvider}, exactly as the ticket
 * scenario does: the backend produces a C2T response, it is PUSHed to an EO whose AP is down, the send fails, and
 * the retry parameters are taken from the reception awareness of whichever leg was resolved.
 * <p>
 * The pMode ({@code samplePModes/domibus-pmode-EDELIVERY-17192-push-pull-legs.xml}) declares one push leg and one
 * pull leg for the same service/action/mpc, differing only by their reception awareness. The retry value is
 * "timeout;attempts;strategy" and with the CONSTANT strategy the interval is timeout/attempts, so:
 * <pre>
 *   c2t_IE3Q02       receptionAwareness         10;10;CONSTANT   -> 10 attempts over 10 min   = one per minute
 *   c2t_IE3Q02_pull  receptionAwarenessPullMode 1200;10;CONSTANT -> 10 attempts over 1200 min = one every 2 hours
 * </pre>
 * The shared pMode declares four EOs; the three that matter for a PUSHed message are:
 * <pre>
 *   EO1  pull process declared FIRST, then the push process    HF3: PULL leg (BUG)   HF4: push leg
 *   EO2  push process declared FIRST, then the pull process    HF3: push leg (ok)    HF4: push leg
 *   EO3  pull process ONLY, no push process at all             HF3: PULL leg (BUG)   HF4: no leg at all
 * </pre>
 * EO3 is the "third EO" of this ticket: on the TAPAS pMode it was simply missing from the responder list of the
 * push process on its agreement, while the pull process - having no initiatorParties - matched every EO. The fourth,
 * EO4, is the mirror image used by EDELIVERY-17292 and is irrelevant here.
 *
 * @author Ionut Breaz
 */
public class Edelivery17192PushLegSelectionTest {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(Edelivery17192PushLegSelectionTest.class);

    private static final String PMODE_URI = "samplePModes/domibus-pmode-EDELIVERY-17192-push-pull-legs.xml";

    private static final String PUSH_LEG = "c2t_IE3Q02";
    private static final String PULL_LEG = "c2t_IE3Q02_pull";
    private static final int PUSH_RETRY_TIMEOUT_MINUTES = 10;
    private static final int PULL_RETRY_TIMEOUT_MINUTES = 1200;

    private static final String TAXUD_PARTY_ID = "sti-taxud";
    private static final String AUTHORITY_TYPE = "urn:oasis:names:tc:ebcore:partyid-type:unregistered:eu-customs:auth";
    private static final String EORI_TYPE = "urn:oasis:names:tc:ebcore:partyid-type:unregistered:eu-customs:EORI";

    /** EO1 - the pMode declares pullC2TProcessEO1 BEFORE pushC2TProcessEO1. */
    private static final String EO1_PARTY_ID = "EO100000001";
    /** EO2 - the pMode declares pushC2TProcessEO2 BEFORE pullC2TProcessEO2. */
    private static final String EO2_PARTY_ID = "EO200000002";
    /** EO3 - the pMode declares pullC2TProcessEO3 only; there is no push process for this EO. */
    private static final String EO3_PARTY_ID = "EO300000003";

    private Configuration configuration;
    private TestUserMessageSender userMessageSender;
    /** The leg that {@code sendMessage} handed to the reliability service, i.e. the one driving the retries. */
    private LegConfiguration legUsedForRetries;
    private boolean handleReliabilityCalled;

    @Before
    public void setUp() throws Exception {
        configuration = loadPMode();

        Map<String, Boolean> properties = new HashMap<>();
        properties.put(DOMIBUS_PARTYINFO_ROLES_VALIDATION_ENABLED, true);
        properties.put(DOMIBUS_PMODE_LEGCONFIGURATION_MPC_ENABLED, false);
        properties.put(DOMIBUS_PMODE_LEGCONFIGURATION_MPC_VALIDATION_ENABLED, false);
        properties.put(DOMIBUS_PMODE_DIAGNOSTICS_ENABLED, false);
        properties.put(DOMIBUS_PULL_DYNAMIC_INITIATOR, true);
        DomibusPropertyProvider domibusPropertyProvider = booleanPropertyProvider(properties);

        CachingPModeProvider pModeProvider = new CachingPModeProvider(DomainService.DEFAULT_DOMAIN);
        setField(pModeProvider, CachingPModeProvider.class, "configuration", configuration);
        setField(pModeProvider, PModeProvider.class, "domibusPropertyProvider", domibusPropertyProvider);
        setField(pModeProvider, CachingPModeProvider.class, "processPartyExtractorProvider", new ProcessPartyExtractorProvider());
        setField(pModeProvider, CachingPModeProvider.class, "pullProcessValidator", new PullProcessValidator(domibusPropertyProvider));

        userMessageSender = new TestUserMessageSender();
        setField(userMessageSender, AbstractUserMessageSender.class, "pModeProvider", pModeProvider);
        setField(userMessageSender, AbstractUserMessageSender.class, "policyService", policyServiceThatStopsTheSend());
        setField(userMessageSender, AbstractUserMessageSender.class, "reliabilityService", reliabilityServiceCapturingTheLeg());
        setField(userMessageSender, AbstractUserMessageSender.class, "reliabilityChecker", new SilentReliabilityChecker());
    }

    /**
     * EO1 - PULL process declared FIRST, push process second.
     * <p>
     * Both processes match the pushed message, and without a processing type the provider simply keeps the first one
     * declared. On HF3 this returns c2t_IE3Q02_pull and the response is retried every 2 hours instead of every minute.
     * On HF4 the pull process is filtered out and the push leg is used.
     */
    @Test
    public void eo1_pullProcessDeclaredFirst_usesThePushLeg() {
        sendPushMessageTo(EO1_PARTY_ID);
        logResolvedLeg("EO1");

        assertLegUsedForRetries(PUSH_LEG, PUSH_RETRY_TIMEOUT_MINUTES,
                "EO1 (pull process declared first): the pushed message must not take the pull leg");
    }

    /**
     * EO2 - PUSH process declared FIRST, pull process second.
     * <p>
     * Both processes match here too, but the push process happens to be declared first, so the correct leg is picked
     * on HF3 as well. This is the control case: it is why only some EOs were impacted in production, and it shows the
     * HF4 filter does not change the behaviour of the EOs that were already working.
     */
    @Test
    public void eo2_pushProcessDeclaredFirst_usesThePushLeg() {
        sendPushMessageTo(EO2_PARTY_ID);
        logResolvedLeg("EO2");

        assertLegUsedForRetries(PUSH_LEG, PUSH_RETRY_TIMEOUT_MINUTES,
                "EO2 (push process declared first): the push leg was already being used on HF3 and must stay");
    }

    /**
     * EO3 - PULL process ONLY, no push process at all. This is the "third EO" of the ticket.
     * <p>
     * On HF3 the pull process is the only candidate, so the pushed message silently borrows c2t_IE3Q02_pull and is
     * retried every 2 hours for 20 hours. On HF4 no process matches: sendMessage gets an EbMS3Exception, no leg
     * reaches the reliability service, and the message is failed instead of being retried with pull parameters.
     */
    @Test
    public void eo3_noPushProcess_resolvesNoLegAtAll() {
        sendPushMessageTo(EO3_PARTY_ID);
        logResolvedLeg("EO3");

        assertTrue("sendMessage must always hand the outcome to the reliability service", handleReliabilityCalled);
        assertNull("EO3 (no push process): no leg must be resolved, so the message is failed rather than retried "
                + "with the pull reception awareness - but " + describeResolvedLeg(), legUsedForRetries);
    }

    /** Names the resolved leg and its retry settings, so a failure is readable without digging into the log. */
    private String describeResolvedLeg() {
        if (legUsedForRetries == null) {
            return "no leg was resolved";
        }
        ReceptionAwareness receptionAwareness = legUsedForRetries.getReceptionAwareness();
        return "leg [" + legUsedForRetries.getName() + "] was used, with retry ["
                + receptionAwareness.getRetryTimeout() + ";" + receptionAwareness.getRetryCount() + ";"
                + receptionAwareness.getStrategy() + "], i.e. one attempt every "
                + (receptionAwareness.getRetryTimeout() / receptionAwareness.getRetryCount()) + " minute(s)";
    }

    private void logResolvedLeg(String eo) {
        if (legUsedForRetries == null) {
            LOG.info("[{}] no leg was resolved, the message will be failed", eo);
        } else {
            LOG.info("[{}] leg used for the retries: [{}] with retry timeout [{}] minutes", eo,
                    legUsedForRetries.getName(), legUsedForRetries.getReceptionAwareness().getRetryTimeout());
        }
    }

    private void assertLegUsedForRetries(String expectedLeg, int expectedRetryTimeout, String message) {
        assertTrue("sendMessage must always hand the outcome to the reliability service", handleReliabilityCalled);
        assertNotNull(message + " - but no leg was resolved at all", legUsedForRetries);

        assertEquals(message + " - " + describeResolvedLeg(), expectedLeg, legUsedForRetries.getName());
        assertEquals(message + " - wrong reception awareness, " + describeResolvedLeg(),
                expectedRetryTimeout, legUsedForRetries.getReceptionAwareness().getRetryTimeout());
    }

    /**
     * The ticket scenario: the backend produced a C2T response and Domibus pushes it to an EO whose AP is down.
     */
    private void sendPushMessageTo(String eoPartyId) {
        UserMessage userMessage = c2tResponseTo(eoPartyId);

        UserMessageLog userMessageLog = new UserMessageLog();
        userMessageLog.setProcessingType(ProcessingType.PUSH);
        userMessageLog.setReceived(new java.util.Date());

        userMessageSender.sendMessage(userMessage, userMessageLog);
    }

    private UserMessage c2tResponseTo(String eoPartyId) {
        UserMessage result = new UserMessage();
        result.setMessageId("edelivery-17192-response-to-" + eoPartyId);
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

    /**
     * Concrete sender: everything after the leg resolution is out of scope, the send is stopped by the policy service.
     */
    private static class TestUserMessageSender extends AbstractUserMessageSender {
        @Override
        protected SOAPMessage createSOAPMessage(UserMessage userMessage, LegConfiguration legConfiguration) {
            throw new IllegalStateException("The send must not reach the SOAP message creation in this test");
        }

        @Override
        protected DomibusLogger getLog() {
            return LOG;
        }
    }

    /** {@code handleEbms3Exception} persists an error log, which is out of scope here. */
    private static class SilentReliabilityChecker extends ReliabilityChecker {
        @Override
        public void handleEbms3Exception(EbMS3Exception exceptionToHandle, UserMessage userMessage) {
            LOG.info("Send stopped by [{}]", exceptionToHandle.getErrorDetail());
        }
    }

    /**
     * Stops the send right after the leg has been resolved: sendMessage turns this into an EbMS3Exception and goes to
     * its finally block, where the leg it resolved is handed to the reliability service - the same leg that would have
     * driven the retries.
     */
    private PolicyService policyServiceThatStopsTheSend() {
        InvocationHandler handler = new InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] args) {
                if ("parsePolicy".equals(method.getName())) {
                    throw new ConfigurationException("policy parsing is out of scope for this test");
                }
                return null;
            }
        };
        return (PolicyService) Proxy.newProxyInstance(PolicyService.class.getClassLoader(),
                new Class<?>[]{PolicyService.class}, handler);
    }

    private ReliabilityService reliabilityServiceCapturingTheLeg() {
        InvocationHandler handler = new InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] args) {
                switch (method.getName()) {
                    case "handleReliability":
                        handleReliabilityCalled = true;
                        legUsedForRetries = ((ReliabilityDTO) args[0]).getLegConfiguration();
                        return null;
                    case "isSmartRetryEnabledForParty":
                    case "isPartyReachable":
                        return false;
                    default:
                        return null;
                }
            }
        };
        return (ReliabilityService) Proxy.newProxyInstance(ReliabilityService.class.getClassLoader(),
                new Class<?>[]{ReliabilityService.class}, handler);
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

    private void setField(Object target, Class<?> declaringClass, String fieldName, Object value) throws Exception {
        Field field = declaringClass.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(target, value);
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
