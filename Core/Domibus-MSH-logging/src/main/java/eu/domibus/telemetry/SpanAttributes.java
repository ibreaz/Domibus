package eu.domibus.telemetry;

/**
 * Attribute names (keys) set on OpenTelemetry spans/events throughout the Domibus instrumentation.
 * Centralized here so the same value is always recorded under the same attribute name and can be
 * queried consistently in Kibana/Elastic APM.
 */
public class SpanAttributes {

    private SpanAttributes() {
    }

    /** Message identifier of the user message flowing through the pipeline. */
    public static final String MESSAGE_ID = "message.id";

    public static final String CORRELATION_ID = "correlation.id";

    /** AS4 message identifier returned after submission (distinct from {@link #MESSAGE_ID}). */
    public static final String MESSAGE_ID_AS4 = "message.id.as4";

    /** Database entity id of the message. */
    public static final String MESSAGE_ENTITY_ID = "message.entityId";

    /** Processing type of the message (e.g. PUSH/PULL). */
    public static final String MESSAGE_PROCESSING_TYPE = "message.processingType";

    /** MSH role recorded on the message (RECEIVING/SENDING). */
    public static final String MESSAGE_ROLE = "message.role";

    /** Originating party id of the message. */
    public static final String MESSAGE_FROM = "message.from";

    /** Destination party id of the message. */
    public static final String MESSAGE_TO = "message.to";

    /** Domain code the message belongs to. */
    public static final String DOMAIN_CODE = "domain.code";

    /** Receiving party of the user message. */
    public static final String TO_PARTY = "toParty";

    /** Sending party of the user message. */
    public static final String FROM_PARTY = "fromParty";

    /** MSH role of the sender. */
    public static final String ROLE = "role";

    /** JMS destination a message is sent to. */
    public static final String DESTINATION = "destination";

    /** Outcome of a processing step. */
    public static final String PROCESSING_RESULT = "processing.result";

    /** Endpoint URL the message is dispatched to (C3). */
    public static final String RECEIVER_URL = "receiver.url";

    /** Number of SOAP attachments on the outgoing message. */
    public static final String MESSAGE_ATTACHMENTS = "message.attachments";

    /** Conversation id correlating the messages of an exchange. */
    public static final String CONVERSATION_ID = "conversation.id";

    /** JMS correlation id of the backend request/reply. */
    public static final String JMS_CORRELATION_ID = "jms.correlationId";
}
