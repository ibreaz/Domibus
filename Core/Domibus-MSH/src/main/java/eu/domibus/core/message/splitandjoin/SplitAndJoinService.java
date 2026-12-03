package eu.domibus.core.message.splitandjoin;

import eu.domibus.api.ebms3.model.mf.Ebms3MessageFragmentType;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.message.MessageExchangeConfiguration;

import jakarta.xml.soap.SOAPMessage;
import java.io.File;
import java.util.function.BooleanSupplier;

/**
 * Class responsible for handling operations related to SplitAndJoin like: rejoin the source message based on message fragments, etc
 *
 * @author Cosmin Baciu
 * @since 4.1
 */
public interface SplitAndJoinService {

    void createUserFragmentsFromSourceFile(String sourceMessageFileName, SOAPMessage sourceMessageRequest, UserMessage userMessage, String contentTypeString, boolean compression, ProcessingType processingType);

    void handleSourceMessageSplitFailure(long sourceEntityId, int previousSendAttempts, Throwable failure);

    void sendSignalError(String messageId, String ebMS3ErrorCode, String errorDetail, MessageExchangeConfiguration exchangeConfig);

    /**
     * Generates the file name for the source message
     *
     * @param temporaryDirectoryLocation
     * @return
     */
    String generateSourceFileName(String temporaryDirectoryLocation);

    /**
     * Returns the absolute location of the directory used to store the temporary Split and Join files for the current domain,
     * as configured by the property domibus.attachment.temp.storage.location. A relative location is resolved against
     * the Domibus config location. The directory is created if it does not exist.
     *
     * @return the absolute location of the temporary directory
     * @throws SplitAndJoinException if the property is not defined or the directory can't be created
     */
    String getTemporaryDirectoryLocation();

    /**
     * Rejoins the source message file from the message fragments associated to a specific group
     *
     * @param groupId
     * @return
     */
    File rejoinMessageFragments(String groupId);

    SOAPMessage getUserMessage(File sourceMessageFileName, String contentTypeString);

    /**
     * Rejoins the source message from a file present on disk
     *
     * @param groupId
     * @param sourceMessageFile
     * @param backendName
     */
    void rejoinSourceMessage(String groupId, String sourceMessageFile, String backendName);

    /**
     * Marks the SourceMessage as failed
     *
     * @param userMessage The SourceMessage to be marked as failed
     */
    void setSourceMessageAsFailed(final UserMessage userMessage);

    /**
     * Marks a specific MessageFragment as failed
     *
     * @param messageId
     * @param mshRole
     */
    void setUserMessageFragmentAsFailed(String messageId, MSHRole mshRole);

    /**
     * Marks all the MessageFragment messages associated to a specific group as failed, including the SourceMessage
     *
     * @param groupId The groupId for which the failure will be performed
     * @param errorDetail The error detail
     */
    void splitAndJoinSendFailed(final String groupId, final String errorDetail);

    /**
     * Handles the Signal error received from C3 which indicates that there was an error while rejoining the SourceMessage
     *
     * @param messageId The message ID of the SourceMessage
     */
    void handleSourceMessageSignalError(final String messageId);

    /**
     * Generates and sends the receipt associated to the SourceMessage
     *
     * @param sourceMessageId The message ID of the SourceMessage
     * @param exchangeConfig  The MessageExchangeConfiguration to use
     */
    void sendSourceMessageReceipt(String sourceMessageId, MessageExchangeConfiguration exchangeConfig);

    /**
     * Marks all the MessageFragment messages associated to a specific group as failed, including the SourceMessage
     *
     * @param groupId
     * @param sourceMessageId
     * @param ebMS3ErrorCode
     * @param errorDetail
     */
    void splitAndJoinReceiveFailed(String groupId, final String sourceMessageId, String ebMS3ErrorCode, String errorDetail);

    /**
     * Mark the sent/received SplitAndJoin messages as expired based on the joinInterval configuration
     * @param shouldStop if returns true, stop marking expired groups
     */
    void handleExpiredGroups(BooleanSupplier shouldStop);

}
