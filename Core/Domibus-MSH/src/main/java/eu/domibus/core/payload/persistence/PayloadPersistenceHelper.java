package eu.domibus.core.payload.persistence;

import eu.domibus.api.model.PartInfo;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.util.TsidUtil;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.PayloadProfile;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import jakarta.validation.constraints.NotNull;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.time.ZonedDateTime;

/**
 * @author Cosmin Baciu
 * @since 4.1
 */
@Service
public class PayloadPersistenceHelper {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PayloadPersistenceHelper.class);
    private static final String KILOBYTES_UNIT = "kb";

    protected final TsidUtil tsidUtil;

    public PayloadPersistenceHelper(TsidUtil tsidUtil) {
        this.tsidUtil = tsidUtil;
    }

    /**
     * Validates the payload (partInfo) size
     * Disabled if maxSize not defined in {@link PayloadProfile}
     *
     * @param legConfiguration    holding the {@link PayloadProfile}
     * @param totalLength         sum of all the {@link eu.domibus.api.model.PartInfo}
     * @param isPayloadSavedAsync true is the payload was saved asynchronously, false by default
     * @throws InvalidPayloadSizeException Exception thrown if payload size is greater than the maxSize defined in PMode
     */
    public void validatePayloadSize(@NotNull LegConfiguration legConfiguration, long totalLength, boolean isPayloadSavedAsync) throws InvalidPayloadSizeException {
        final PayloadProfile profile = legConfiguration.getPayloadProfile();
        if (profile == null) {
            LOG.debug("payload profile is not defined for leg [{}]", legConfiguration.getName());
            return;
        }
        final String payloadProfileName = profile.getName();
        final Long payloadProfileMaxSize = legConfiguration.getPayloadProfile().getMaxSize();

        if (payloadProfileMaxSize == null || payloadProfileMaxSize < 0) {
            LOG.warn("No validation will be made for [{}] as maxSize has the value [{}]", payloadProfileName, payloadProfileMaxSize);
            return;
        }

        if (totalLength > payloadProfileMaxSize * 1000) {
            throw new InvalidPayloadSizeException(buildProfilePayloadSizeMessage(totalLength, payloadProfileMaxSize, payloadProfileName), isPayloadSavedAsync);
        }
    }


    /**
     * Validates the payload (partInfo) size
     * Disabled if maxSize not defined in {@link eu.domibus.common.model.configuration.Payload}
     *
     * @param partInfo            payload of the userMessage
     * @param isPayloadSavedAsync true is the payload was saved asynchronously, false by default
     * @throws InvalidPayloadSizeException Exception thrown if payload size is greater than the maxSize defined in PMode
     */
    public void validatePayloadSize(@NotNull PartInfo partInfo, boolean isPayloadSavedAsync) throws InvalidPayloadSizeException {
        Long maxSize = partInfo.getMaxSize();

        long length = partInfo.getLength();
        if (maxSize == null || maxSize < 0) {
            LOG.debug("No validation will be made for payload [{}] as maxSize has the value [{}]", partInfo.getHref(), maxSize);
            return;
        }

        if (length > maxSize * 1000) {
            throw new InvalidPayloadSizeException(buildPayloadSizeMessage(length, maxSize, partInfo.getHref()), isPayloadSavedAsync);
        }
    }

    public void validatePayloadSize(@NotNull PartInfo partInfo, long length, boolean isPayloadSavedAsync) throws InvalidPayloadSizeException {
        Long maxSize = partInfo.getMaxSize();

        if (maxSize == null || maxSize < 0) {
            LOG.debug("No validation will be made for payload [{}] as maxSize has the value [{}]", partInfo.getHref(), maxSize);
            return;
        }

        if (length > maxSize * 1000) {
            throw new InvalidPayloadSizeException(buildPayloadSizeMessage(length, maxSize, partInfo.getHref()), isPayloadSavedAsync);
        }
    }

    private String buildProfilePayloadSizeMessage(long payloadLengthBytes, long payloadProfileMaxSize, String payloadProfileName) {
        return "Payload size [" + toDisplayedKilobytes(payloadLengthBytes) + " " + KILOBYTES_UNIT + "] is greater than the maximum value " +
                "defined [" + payloadProfileMaxSize + " " + KILOBYTES_UNIT + "] for profile [" + payloadProfileName + "]";
    }

    private String buildPayloadSizeMessage(long payloadLengthBytes, long maxSizeKilobytes, String payloadHref) {
        return "Payload size [" + toDisplayedKilobytes(payloadLengthBytes) + " " + KILOBYTES_UNIT + "] is greater than the maximum value " +
                "defined [" + maxSizeKilobytes + " " + KILOBYTES_UNIT + "] for payload [" + payloadHref + "]";
    }

    private long toDisplayedKilobytes(long bytes) {
        return (long) Math.ceil(bytes / 1024d);
    }

    public String getPayloadFolder(long databasePartitionHighValue) {
        ZonedDateTime currentDate = tsidUtil.getZonedDateTimeFromTsid(databasePartitionHighValue).minusHours(1L);
        return getPayloadFolder(currentDate);
    }

    public String getPayloadFolder(ZonedDateTime currentDate) {
        return currentDate.getYear() + "/" +
                padLeft(currentDate.getMonthValue()) + "/" +
                padLeft(currentDate.getDayOfMonth()) + "/" +
                padLeft(currentDate.getHour()) + "/";
    }

    /**
     * 1  -> 01
     * 12 -> 12
     *
     * @param i could be a month, day or hour
     * @return {@param i} left padded with '0'
     */
    protected String padLeft(int i) {
        return StringUtils.leftPad(i + "", 2, "0");
    }
}
