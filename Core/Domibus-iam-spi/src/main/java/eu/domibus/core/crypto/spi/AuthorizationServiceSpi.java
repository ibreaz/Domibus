package eu.domibus.core.crypto.spi;

import eu.domibus.core.crypto.spi.model.AuthorizationException;
import eu.domibus.core.crypto.spi.model.UserMessagePmodeData;
import eu.domibus.ext.domain.PullRequestDTO;
import eu.domibus.ext.domain.SecurityProfileDTO;
import eu.domibus.ext.domain.UserMessageDTO;

import java.security.cert.X509Certificate;
import java.util.List;

/**
 * @author Thomas Dussart
 * @since 4.1
 * <p>
 * Custom authorization implementation should implement this class.
 */
public interface AuthorizationServiceSpi {

    /**
     * Authorize a user message based its content, some metadata, the leaf certificate and its trust chaing.
     *
     * @param signingCertificateTrustChain the signing certificate trust chain.
     * @param signingCertificate           the signing certificate
     * @param userMessageDTO               the UserMessage information.
     * @param securityProfileDTO           the SecurityProfile information.
     * @param userMessagePmodeData         a class containing information from domibus configuration.
     * @throws AuthorizationException if the message is not authorized.
     */
    void authorize(
            List<X509Certificate> signingCertificateTrustChain,
            X509Certificate signingCertificate,
            UserMessageDTO userMessageDTO,
            SecurityProfileDTO securityProfileDTO,
            UserMessagePmodeData userMessagePmodeData) throws AuthorizationException;

    /**
     * Authorize a user message based its content, some metadata, the leaf certificate and its trust chain.
     *
     * @param signingCertificateTrustChain the signing certificate trust chain.
     * @param signingCertificate           the signing certificate.
     * @param pullRequestDTO               the PullRequest information.
     * @param securityProfileDTO           the SecurityProfile information.
     * @param pullRequestPmodeData         a class containing information from domibus configuration.
     * @throws AuthorizationException if the message is not authorized.
     */
    void authorize(List<X509Certificate> signingCertificateTrustChain,
                   X509Certificate signingCertificate,
                   PullRequestDTO pullRequestDTO,
                   SecurityProfileDTO securityProfileDTO,
                   PullRequestPmodeData pullRequestPmodeData) throws AuthorizationException;

    /**
     * Authorize the sender of a signal, a receipt or an error, about a user message that this access point sent: only
     * the party the user message was sent to is entitled to acknowledge it or to report an error about it.
     * <p>
     * This is another question than the authorization of a user message. The user message handed over is the one this
     * access point sent, so the party it comes from is this access point, while the certificate is the one the other
     * access point signed the signal with. An implementation must not answer with its check of user messages.
     * <p>
     * The default implementation performs no check, so that an implementation written before signals were authorized
     * goes on working as it did. An implementation overrides this method to decide which certificate may sign a signal.
     *
     * @param signingCertificateTrustChain the trust chain of the certificate the signal was signed with.
     * @param signingCertificate           the certificate the signal was signed with.
     * @param sentUserMessageDTO           the user message the signal refers to, which this access point sent.
     * @param securityProfileDTO           the SecurityProfile information of the signal.
     * @param userMessagePmodeData         information from domibus configuration: its party name is the name of the
     *                                     party the user message was sent to, which is expected to have signed the
     *                                     signal.
     * @throws AuthorizationException if the sender of the signal is not authorized.
     */
    default void authorizeSignalSender(
            List<X509Certificate> signingCertificateTrustChain,
            X509Certificate signingCertificate,
            UserMessageDTO sentUserMessageDTO,
            SecurityProfileDTO securityProfileDTO,
            UserMessagePmodeData userMessagePmodeData) throws AuthorizationException {
        // no check by default, see above
    }

    /**
     * If multiple instances of the AuthorizatoinServiceSpi are found,
     * the system will use the one that has identifier equal with the following property:
     * domibus.extension.iam.authorization.identifier
     *
     * @return the identifier of Authorization implementation.
     */
    String getIdentifier();
}
