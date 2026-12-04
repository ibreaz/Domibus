package eu.domibus.api.authorization;

import eu.domibus.api.model.UserMessage;
import eu.domibus.api.security.SecurityProfile;

import java.security.cert.X509Certificate;
import java.util.List;

/**
 * @author Thomas Dussart
 * @since 4.2
 */
public interface AuthorizationService {

    /**
     * Authorize a UserMessage
     * @param signingCertificateTrustChain the chain of certificate contained in the UserMessage.
     * @param signingCertificate the signing certificate.
     * @param userMessage the UserMessage
     * @param securityProfile the security profile defined in pMode leg configuration
     */
    void authorize(
            List<X509Certificate> signingCertificateTrustChain,
            X509Certificate signingCertificate,
            UserMessage userMessage,
            SecurityProfile securityProfile);


    /**
     * Authorize a PullRequest
     * @param signingCertificateTrustChain the chain of certificate contained in the UserMessage.
     * @param signingCertificate the signing certificate.
     * @param mpcValue the mpc contained in the pull request.
     * @param securityProfile the security profile of the incoming pull request
     */
    void authorize(
            List<X509Certificate> signingCertificateTrustChain,
            X509Certificate signingCertificate,
            String mpcValue,
            SecurityProfile securityProfile);

    /**
     * Authorize the sender of a signal (a receipt or an error) about a UserMessage that this access point sent: the
     * signal must be signed by the party the UserMessage was sent to.
     * @param signingCertificateTrustChain the chain of certificate of the signature of the signal.
     * @param signingCertificate the certificate the signal was signed with.
     * @param sentUserMessage the UserMessage the signal refers to.
     * @param securityProfile the security profile of the incoming signal
     */
    void authorizeSignalSender(
            List<X509Certificate> signingCertificateTrustChain,
            X509Certificate signingCertificate,
            UserMessage sentUserMessage,
            SecurityProfile securityProfile);


}
