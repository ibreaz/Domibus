package eu.domibus.ext.delegate.services.authorization;

import eu.domibus.api.model.From;
import eu.domibus.api.model.PartyId;
import eu.domibus.api.model.PartyInfo;
import eu.domibus.api.model.ServiceEntity;
import eu.domibus.api.model.To;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.pmode.PModeService;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.core.crypto.spi.AuthorizationServiceSpi;
import eu.domibus.core.crypto.spi.PullRequestPmodeData;
import eu.domibus.core.crypto.spi.model.UserMessagePmodeData;
import eu.domibus.ext.delegate.mapper.DomibusExtMapper;
import eu.domibus.ext.domain.PullRequestDTO;
import eu.domibus.ext.domain.SecurityProfileDTO;
import eu.domibus.ext.domain.UserMessageDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests which party {@link AuthorizationServiceDelegate} names to the authorization extension as the expected owner of
 * the signing certificate.
 * <p>
 * A user message is authorized against the party it comes from. A signal about a user message that this access point
 * sent, a receipt or an error, is authorized against the party that user message was sent to: no other party is entitled
 * to acknowledge the message or to report an error about it. The extension is asked about a signal through its method
 * for signals, never through its check of user messages.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
class AuthorizationServiceDelegateTest {

    private static final String FROM_PARTY_NAME = "blue_gw";

    private static final String TO_PARTY_NAME = "red_gw";

    @Mock
    private DomibusExtMapper domibusExtMapper;

    @Mock
    private PModeService pModeService;

    @Mock
    private AuthorizationSpiProviderImpl authorizationSpiProviderImpl;

    @InjectMocks
    private AuthorizationServiceDelegate authorizationServiceDelegate;

    @Mock
    private AuthorizationServiceSpi authorizationServiceSpi;

    @Mock
    private X509Certificate signingCertificate;

    @Mock
    private SecurityProfile securityProfile;

    private final List<X509Certificate> signingCertificateTrustChain = Collections.emptyList();

    private UserMessage userMessage;

    @BeforeEach
    void userMessageFromBlueToRed() {
        MockitoAnnotations.openMocks(this);
        PartyId fromPartyId = partyId("domibus-blue");
        PartyId toPartyId = partyId("domibus-red");
        From from = new From();
        from.setFromPartyId(fromPartyId);
        To to = new To();
        to.setToPartyId(toPartyId);
        PartyInfo partyInfo = new PartyInfo();
        partyInfo.setFrom(from);
        partyInfo.setTo(to);
        ServiceEntity service = new ServiceEntity();
        service.setValue("bdx:noprocess");
        service.setType("tc1");
        userMessage = new UserMessage();
        userMessage.setPartyInfo(partyInfo);
        userMessage.setService(service);

        when(pModeService.findPartyName(fromPartyId.getValue(), fromPartyId.getType())).thenReturn(FROM_PARTY_NAME);
        when(pModeService.findPartyName(toPartyId.getValue(), toPartyId.getType())).thenReturn(TO_PARTY_NAME);
        when(authorizationSpiProviderImpl.getAuthorizationService()).thenReturn(authorizationServiceSpi);
    }

    @Test
    void userMessageIsAuthorizedAgainstThePartyItComesFrom() {
        authorizationServiceDelegate.authorize(signingCertificateTrustChain, signingCertificate, userMessage, securityProfile);

        assertEquals(FROM_PARTY_NAME, authorizedPartyName());
    }

    @Test
    void signalIsAuthorizedAgainstThePartyTheUserMessageWasSentTo() {
        authorizationServiceDelegate.authorizeSignalSender(signingCertificateTrustChain, signingCertificate, userMessage, securityProfile);

        ArgumentCaptor<UserMessagePmodeData> userMessagePmodeDataCaptor = ArgumentCaptor.forClass(UserMessagePmodeData.class);
        verify(authorizationServiceSpi).authorizeSignalSender(eq(signingCertificateTrustChain), eq(signingCertificate), any(), any(), userMessagePmodeDataCaptor.capture());
        assertEquals(TO_PARTY_NAME, userMessagePmodeDataCaptor.getValue().getPartyName(),
                "F4: a receipt or an error must be signed by the party the message was sent to, not by any trusted party");
    }

    /**
     * An authorization extension written before signals were authorized implements the checks of user messages and of
     * pull requests only. It must not be asked about a signal through its check of user messages: it would be handed
     * the message this access point sent together with the certificate of the other access point, with no way to tell
     * that the question is about a receipt, and an extension that decides on the content of the message would then
     * refuse genuine receipts.
     */
    @Test
    void extensionThatOnlyChecksUserMessagesAndPullRequestsIsNotAskedAboutASignal() {
        UserMessagesAndPullRequestsOnlyExtension extension = new UserMessagesAndPullRequestsOnlyExtension();
        when(authorizationSpiProviderImpl.getAuthorizationService()).thenReturn(extension);

        authorizationServiceDelegate.authorizeSignalSender(signingCertificateTrustChain, signingCertificate, userMessage, securityProfile);

        assertEquals(0, extension.getUserMessageChecks(), "The check of user messages must not be used for a signal");
    }

    /**
     * An authorization extension as they were written before signals were authorized: it implements what the
     * interface required then, and counts how often its check of user messages is used.
     */
    private static class UserMessagesAndPullRequestsOnlyExtension implements AuthorizationServiceSpi {

        private int userMessageChecks;

        @Override
        public void authorize(List<X509Certificate> signingCertificateTrustChain, X509Certificate signingCertificate,
                              UserMessageDTO userMessageDTO, SecurityProfileDTO securityProfileDTO, UserMessagePmodeData userMessagePmodeData) {
            userMessageChecks++;
        }

        @Override
        public void authorize(List<X509Certificate> signingCertificateTrustChain, X509Certificate signingCertificate,
                              PullRequestDTO pullRequestDTO, SecurityProfileDTO securityProfileDTO, PullRequestPmodeData pullRequestPmodeData) {
            // pull requests are not what this test is about
        }

        @Override
        public String getIdentifier() {
            return "USER_MESSAGES_AND_PULL_REQUESTS_ONLY";
        }

        int getUserMessageChecks() {
            return userMessageChecks;
        }
    }

    private String authorizedPartyName() {
        ArgumentCaptor<UserMessagePmodeData> userMessagePmodeDataCaptor = ArgumentCaptor.forClass(UserMessagePmodeData.class);
        verify(authorizationServiceSpi).authorize(eq(signingCertificateTrustChain), eq(signingCertificate), any(), any(), userMessagePmodeDataCaptor.capture());
        return userMessagePmodeDataCaptor.getValue().getPartyName();
    }

    private PartyId partyId(String value) {
        PartyId partyId = new PartyId();
        partyId.setValue(value);
        partyId.setType("urn:oasis:names:tc:ebcore:partyid-type:unregistered");
        return partyId;
    }
}
