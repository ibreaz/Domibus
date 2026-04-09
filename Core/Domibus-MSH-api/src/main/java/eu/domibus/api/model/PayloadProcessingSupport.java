package eu.domibus.api.model;

/**
 * Shared helper for payload processing lifecycle fields.
 * 
 * @author Ion Perpegel
 * @since 5.2.1
 */
public final class PayloadProcessingSupport {

    private PayloadProcessingSupport() {
    }

    public static void apply(PartInfo partInfo, PayloadType payloadType, PayloadProcessingState processingState) {
        apply(partInfo, payloadType, processingState, null);
    }

    public static void apply(PartInfo partInfo, PayloadType payloadType, PayloadProcessingState processingState, String processingDetail) {
        if (partInfo == null) {
            return;
        }

        partInfo.setType(payloadType);
        partInfo.setProcessingState(processingState);
        partInfo.setProcessingDetail(hasText(processingDetail) ? processingDetail : defaultProcessingDetail(payloadType, processingState));
    }

    public static String defaultProcessingDetail(PayloadType payloadType, PayloadProcessingState state) {
        if (state == null) {
            return null;
        }

        if (state == PayloadProcessingState.COMPLETED) {
            return "Payload processed successfully";
        }

        if (state == PayloadProcessingState.FAILED) {
            return "Payload processing failed";
        }

        if (state == PayloadProcessingState.NOT_STARTED) {
            if (payloadType == PayloadType.REFERENCE) {
                return "Waiting for file-reference processing";
            }
            if (payloadType == PayloadType.MANUAL_UPLOAD) {
                return "Waiting for attachment upload";
            }
            return "Payload processing not started";
        }

        if (state == PayloadProcessingState.IN_PROGRESS) {
            if (payloadType == PayloadType.REFERENCE) {
                return "File reference download started";
            }
            if (payloadType == PayloadType.MANUAL_UPLOAD) {
                return "Attachment upload in progress";
            }
            return "Payload processing in progress";
        }

        return null;
    }

    private static boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }
}