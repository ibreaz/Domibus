package eu.domibus.api.pmode;

import eu.domibus.api.model.DynamicDiscoveryValueSource;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.pmode.domain.LegConfiguration;

import java.util.List;

/**
 * @author Cosmin Baciu
 * @since 3.3
 */
public interface PModeService {

    LegConfiguration getLegConfiguration(String legName) throws PModeException;

    byte[] getPModeFile(long id);

    PModeArchiveInfo getCurrentPMode();

    /**
     * Uploads a new pMode file that becames the current one
     *
     * @param bytes       The byte array representing the pMode content
     * @param description a description of the upload operation
     * @return a list of issues( notes or warnings) if any encountered
     * @throws PModeException In case there are any validation errors amongst the issues, an exception is raised
     */
    List<ValidationIssue> updatePModeFile(byte[] bytes, String description) throws PModeException;

    /**
     * Find the pmode configured name of a party from its partyId value and type.
     *
     * @param partyId     the party id value.
     * @param partyIdType the party type.
     * @return the party name.
     */
    String findPartyName(String partyId, String partyIdType);

    /**
     * Find the pmode configured name of an action from its value.
     *
     * @param action the action value.
     * @return the action name.
     */
    String findActionName(String action);

    /**
     * Find the pmode configured name of a service from its value and type.
     *
     * @param service     the service value.
     * @param serviceType the service type.
     * @return the service name.
     */
    String findServiceName(String service, String serviceType);

    /**
     * Find the pmode configured name of a mpc from its value.
     *
     * @param mpc the mpc value.
     * @return the mpc name.
     */
    String findMpcName(String mpc);


    /**
     * Resolves the outbound PUSH URL from the message's discovery source/context. With DDC enabled,
     * a dynamic receiver requires its lookup URL: absence must not silently fall back to the party's
     * endpoint, which may have been updated by discovery for another destination. Static PARTY_TO
     * and DDC-disabled sending retain the configured endpoint. This read does not itself query SMP.
     *
     * @param partyName already resolved internal PMode receiver name
     * @param partyEndpoint configured endpoint, retained for non-DDC/static routing
     * @param dynamicParty status of the already resolved receiver, avoiding a second party lookup
     * @param userMessage message supplying recipient or PARTY_TO context fields
     * @param dynamicDiscoveryValueSource effective lookup source for the send attempt
     * @return lookup URL or the configured endpoint where static/non-DDC routing permits it
     * @throws PModeException if DDC is enabled for a dynamic receiver but its lookup URL is absent
     */
    String getReceiverPartyEndpoint(String partyName, String partyEndpoint, boolean dynamicParty,
                                   UserMessage userMessage, DynamicDiscoveryValueSource dynamicDiscoveryValueSource);

    String findProcessingType(UserMessage userMessage) throws Exception;
}
