package eu.domibus.telemetry;

/**
 * Span names. The names starting with {@code domibus.} follow {@code domibus.<flow>.<step>[.<detail>]}: lowercase, levels separated by '.', words by '_';
 * a step shared by several flows is named after its area. Variable values (message id, queue, domain) go only in attributes. These spans are
 * INTERNAL, the OpenTelemetry agent creates the HTTP and JMS spans. The other names predate this scheme and are kept for the existing dashboards.
 */
public class SpanNames {
    public static final String PROCESS_JMS_MESSAGE = "process.jms.Message";
    public static final String PROCESS_JMS_SEND_USER_MESSAGE = "process.jms.sendUserMessage";
    public static final String PROCESS_JMS_DISPATCH = "process.jms.dispatch";
    public static final String INVOKE_INCOMING_USER_MESSAGE = "invoke.incoming_user_message";
    public static final String PROCESS_JMS_DELIVER_MESSAGE = "process.jms.deliverMessage";
    public static final String PROCESS_SUBMIT_REQUEST = "process.SubmitRequest";
    public static final String PROCESS_JMS_OUTGOING_USER_MESSAGE = "process.jms.outgoing_user_message";
    public static final String SAVE_USER_MESSAGE = "save.UserMessage";
    public static final String VALIDATE_SUBMISSION = "validate.Submission";
    public static final String PROCESS_SUBMISSION = "process.Submission";
    public static final String FIND_OR_CREATE_MPC = "find_or_create.mpc";
    public static final String TRANSFORM_SUBMISSION = "transform.Submission";
    public static final String VALIDATE_USER_MESSAGE = "validate.UserMessage";
    public static final String SCHEDULE_SOURCE_MESSAGE_SENDING = "scheduleSourceMessageSending";
    public static final String SUBMIT_FROM_OLD_PLUGIN = "submitFromOldPlugin";
    public static final String SAVE_INCOMING_MESSAGE = "saveIncomingMessage";
    public static final String RESOLVE_PMODE = "resolve.pmode";
    public static final String VERIFY_CERTIFICATES = "verify.certificates";
    public static final String BUILD_SIGN_SOAP_MESSAGE = "build.sign.soapMessage";
    public static final String SEND_SOAP_OVER_HTTP = "dispatch.http.send";
    public static final String JMS_PLUGIN_RECEIVE_MESSAGE = "process.jms.receiveMessage";
    public static final String JMS_PLUGIN_SUBMIT_MESSAGE = "process.jms.submitMessage";
    public static final String JMS_PLUGIN_SEND_REPLY = "process.jms.sendReply";
    public static final String SEND_MESSAGE_TO_QUEUE_FOUR = "sendMessageToQueue.four";
    public static final String SEND_MESSAGE_TO_QUEUE_THREE = "sendMessageToQueue.three";
    public static final String SEND_MESSAGE_TO_QUEUE_ONE = "sendMessageToQueue.one";
    public static final String SEND_MESSAGE_TO_QUEUE_TWO = "sendMessageToQueue.two";
    public static final String SEND_MESSAGE_TO_QUEUE_FIVE = "sendMessageToQueue.five";

    public static final String PAYLOAD_STORE = "domibus.payload.store";
    public static final String RECEIPT_GENERATE = "domibus.receipt.generate";
    public static final String NON_REPUDIATION_SAVE = "domibus.nonrepudiation.save";

    public static final String INBOUND_VALIDATE = "domibus.inbound.validate";

    public static final String OUTBOUND_RECEIPT_VERIFY = "domibus.outbound.receipt.verify";
    public static final String OUTBOUND_RELIABILITY_HANDLE = "domibus.outbound.reliability.handle";

    public static final String PLUGIN_WS_DOWNLOAD = "domibus.plugin.ws.download";
    public static final String PLUGIN_WS_NOTIFICATION_PUSH = "domibus.plugin.ws.notification.push";
    public static final String PLUGIN_JMS_NOTIFICATION_SEND = "domibus.plugin.jms.notification.send";

    public static final String NOTIFICATION_SEND = "domibus.notification.send";
    public static final String NOTIFICATION_ASYNC_DELIVER = "domibus.notification.async.deliver";

    public static final String PULL_INITIATE = "domibus.pull.initiate";
    public static final String PULL_REQUEST_SEND = "domibus.pull.request.send";
    public static final String PULL_REQUEST_HANDLE = "domibus.pull.request.handle";
    public static final String PULL_RECEIPT_SEND = "domibus.pull.receipt.send";
    public static final String PULL_RECEIPT_HANDLE = "domibus.pull.receipt.handle";

    public static final String RETENTION_RUN = "domibus.retention.run";
    public static final String RETENTION_MESSAGES_DELETE = "domibus.retention.messages.delete";
    public static final String RETENTION_PARTITIONS_DROP = "domibus.retention.partitions.drop";

    public static final String EARCHIVE_BATCH_CREATE = "domibus.earchive.batch.create";
    public static final String EARCHIVE_BATCH_EXPORT = "domibus.earchive.batch.export";
    public static final String EARCHIVE_SIP_CREATE = "domibus.earchive.sip.create";
    public static final String EARCHIVE_METS_CREATE = "domibus.earchive.mets.create";

    public static final String SPLITJOIN_SPLIT = "domibus.splitjoin.split";
    public static final String SPLITJOIN_FRAGMENTS_JOIN = "domibus.splitjoin.fragments.join";
    public static final String SPLITJOIN_SOURCE_MESSAGE_REJOIN = "domibus.splitjoin.source_message.rejoin";
    public static final String SPLITJOIN_GROUPS_CLEANUP = "domibus.splitjoin.groups.cleanup";
    public static final String SPLITJOIN_GROUP_FAIL = "domibus.splitjoin.group.fail";
}
