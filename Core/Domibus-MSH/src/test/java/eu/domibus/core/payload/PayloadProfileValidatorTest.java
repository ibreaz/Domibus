package eu.domibus.core.payload;

import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.PartProperty;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Payload;
import eu.domibus.common.model.configuration.PayloadProfile;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.plugin.notification.BackendNotificationServiceTest;
import mockit.Expectations;
import mockit.Injectable;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.*;

import static eu.domibus.api.model.Property.MIME_TYPE;
import static eu.domibus.messaging.MessageConstants.COMPRESSION_PROPERTY_KEY;
import static eu.domibus.messaging.MessageConstants.COMPRESSION_PROPERTY_VALUE;
import static org.mockito.Mockito.when;

@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
class PayloadProfileValidatorTest {
    private static final String MIME_TYPE_VALUE = "gzip";
    private static final String PART_HREF = "cid:message";

    @InjectMocks
    PayloadProfileValidator payloadProfileValidator;

    @Injectable
    PartInfoService partInfoService;

    UserMessage userMessage;


    @BeforeEach
    void setUp() {
        userMessage = new UserMessage();
        userMessage.setMessageId("messageId");
    }

    private PartInfo getPartInfo(String href, PartProperty partProperty) {
        PartInfo partInfo = new PartInfo();
        if (partProperty != null) {
            partInfo.setPartProperties(Collections.singleton(partProperty));
        }
        partInfo.setHref(href);
        partInfo.setMime(MIME_TYPE_VALUE);
        return partInfo;
    }

    private PartProperty getPartProperty(String someOtherValue) {
        PartProperty property = new PartProperty();
        property.setName(COMPRESSION_PROPERTY_KEY);
        property.setValue(someOtherValue);

        return property;
    }

    @Test
    void validateCompressPartInfoUnexpectedCompressionType() {
        PartInfo partInfo = getPartInfo(BackendNotificationServiceTest.HREF, getPartProperty("someOtherValue"));

        Assertions.assertThrows(EbMS3Exception.class,
                () -> payloadProfileValidator.validate(userMessage, Collections.singletonList(partInfo), getLegConfiguration(null)));
    }

    @Test
    void validateCompressPartInfoMissingMimeType() {
        PartInfo partInfo = getPartInfo(BackendNotificationServiceTest.HREF, getPartProperty(COMPRESSION_PROPERTY_VALUE));

        Assertions.assertThrows(EbMS3Exception.class,
                () -> payloadProfileValidator.validate(userMessage, Collections.singletonList(partInfo), getLegConfiguration(null)));
    }

    @Test
    void validatePayloadProfileNotMatchingCid(@Mock PayloadProfile payloadProfile) {
        Payload payload = getPayload("", "");
        when(payloadProfile.getPayloads()).thenReturn(Collections.singleton(payload));
        PartInfo partInfo = new PartInfo();
        PartProperty propertyCompression = new PartProperty();
        propertyCompression.setName(COMPRESSION_PROPERTY_KEY);
        propertyCompression.setValue(COMPRESSION_PROPERTY_VALUE);
        PartProperty propertyMimeType = new PartProperty();
        propertyMimeType.setName(MIME_TYPE);
        propertyMimeType.setValue(MIME_TYPE_VALUE);
        partInfo.setPartProperties(new HashSet<>(Arrays.asList(propertyCompression, propertyMimeType)));

        Assertions.assertThrows(EbMS3Exception.class,
                () -> payloadProfileValidator.validate(userMessage, Collections.singletonList(partInfo), getLegConfiguration(payloadProfile)));
    }

    @Test
    void validatePayloadProfileWithoutPayloads_null(@Mock PayloadProfile payloadProfile) throws EbMS3Exception {

        when(payloadProfile.getPayloads()).thenReturn(null);

        payloadProfileValidator.validate(userMessage, new ArrayList<>(), getLegConfiguration(payloadProfile));
    }

    @Test
    void validatePayloadProfileWithoutPayloads_empty(@Mock PayloadProfile payloadProfile) throws EbMS3Exception {

        when(payloadProfile.getPayloads()).thenReturn(new HashSet<>());

        payloadProfileValidator.validate(userMessage, new ArrayList<>(), getLegConfiguration(payloadProfile));
    }

    @Test
    void validatePayloadProfileNotMatchingMimeType(@Mock PayloadProfile payloadProfile) {
        Payload payload = getPayload("", "otherMimeType");
        when(payloadProfile.getPayloads()).thenReturn(Collections.singleton(payload));
        PartInfo partInfo = buildPartInfo();
        partInfo.setLength(1);

        Assertions.assertThrows(EbMS3Exception.class,
                () -> payloadProfileValidator.validate(userMessage, Collections.singletonList(partInfo), getLegConfiguration(payloadProfile)));
    }

    @Test
    void validatePayloadProfileNotMatchingMimeTypeForReferencePayloadWithPendingDownload(@Injectable PayloadProfile payloadProfile) {
        new Expectations() {{
            payloadProfile.getPayloads();
            Payload payload = getPayload("", "otherMimeType");
            result = Collections.singleton(payload);

            partInfoService.hasMissingContent((PartInfo) any);
            result = true;
        }};

        PartInfo partInfo = buildPartInfo();
        partInfo.setFileName("file:///tmp/payload.txt");

        Assertions.assertThrows(EbMS3Exception.class,
                () -> payloadProfileValidator.validate(userMessage, Collections.singletonList(partInfo), getLegConfiguration(payloadProfile)));
    }

    @Test
    void validatePayloadProfileNotMatchingMimeTypeForMissingManualUpload(@Injectable PayloadProfile payloadProfile) {
        new Expectations() {{
            payloadProfile.getPayloads();
            Payload payload = getPayload("", "otherMimeType");
            result = Collections.singleton(payload);

            partInfoService.hasMissingContent((PartInfo) any);
            result = true;
        }};

        PartInfo partInfo = buildPartInfo();

        Assertions.assertThrows(EbMS3Exception.class,
                () -> payloadProfileValidator.validate(userMessage, Collections.singletonList(partInfo), getLegConfiguration(payloadProfile)));
    }

    private LegConfiguration getLegConfiguration(PayloadProfile payloadProfile) {
        LegConfiguration legConfiguration = new LegConfiguration();
        legConfiguration.setCompressPayloads(true);
        legConfiguration.setPayloadProfile(payloadProfile);
        return legConfiguration;
    }

    private PartInfo buildPartInfo() {
        return buildPartInfo(PayloadProfileValidatorTest.PART_HREF);
    }

    private PartInfo buildPartInfo(String partHref) {
        PartInfo partInfo = new PartInfo();
        partInfo.setHref(partHref);
        PartProperty propertyCompression = new PartProperty();
        propertyCompression.setName(COMPRESSION_PROPERTY_KEY);
        propertyCompression.setValue(COMPRESSION_PROPERTY_VALUE);
        PartProperty propertyMimeType = new PartProperty();
        propertyMimeType.setName(MIME_TYPE);
        propertyMimeType.setValue(MIME_TYPE_VALUE);
        partInfo.setPartProperties(new HashSet<>(Arrays.asList(propertyCompression, propertyMimeType)));
        return partInfo;
    }

    @Test
    void validatePayloadProfileRequiredLegPayloadIsMissing(@Mock PayloadProfile payloadProfile) {
        Payload payload = getPayload("mimeTypePayload", MIME_TYPE_VALUE);
        Payload requiredPartInfo = getPayload("requiredPayload", "");
        requiredPartInfo.setRequired(true);
        when(payloadProfile.getPayloads()).thenReturn(new HashSet<>(Arrays.asList(payload, requiredPartInfo)));
        PartInfo partInfo = buildPartInfo();

        Assertions.assertThrows(EbMS3Exception.class,
                () -> payloadProfileValidator.validate(userMessage, Collections.singletonList(partInfo), getLegConfiguration(payloadProfile)));
    }

    @Test
    void validatePayloadProfileNotRequiredLegPayloadIsMissing(@Mock PayloadProfile payloadProfile) throws EbMS3Exception {
        Payload payload = getPayload("mimeTypePayload", MIME_TYPE_VALUE);
        Payload requiredPartInfo = getPayload("requiredPayload", "");
        requiredPartInfo.setRequired(false);
        when(payloadProfile.getPayloads()).thenReturn(new HashSet<>(Arrays.asList(payload, requiredPartInfo)));
        PartInfo partInfo = buildPartInfo();

        payloadProfileValidator.validate(userMessage, Collections.singletonList(partInfo), getLegConfiguration(payloadProfile));
    }

    @Test
    void validatePayloadProfileNoPayloadIsMissing(@Mock PayloadProfile payloadProfile) throws EbMS3Exception {
        Payload payload = getPayload("", MIME_TYPE_VALUE);
        when(payloadProfile.getPayloads()).thenReturn(Collections.singleton(payload));
        PartInfo partInfo = buildPartInfo();

        payloadProfileValidator.validate(userMessage, Collections.singletonList(partInfo), getLegConfiguration(payloadProfile));
    }

    @Test
    void validateCidRegex() throws EbMS3Exception {
        PayloadProfile payloadProfile = getPayloadProfile(getPayload("Regex Cid", MIME_TYPE_VALUE, "regex((cid):([A-Za-z0-9._-])*)"));
        PartInfo partInfo = buildPartInfo("cid:test");

        payloadProfileValidator.validate(userMessage, Collections.singletonList(partInfo), getLegConfiguration(payloadProfile));
    }

    @Test
    void validateCidMimeTypeRegex() throws EbMS3Exception {
        PayloadProfile payloadProfile = getPayloadProfile(getPayload("Regex Cid", "regex(.*)", "regex((cid):([A-Za-z0-9._-])*)"));
        PartInfo partInfo = buildPartInfo("cid:test");

        payloadProfileValidator.validate(userMessage, Collections.singletonList(partInfo), getLegConfiguration(payloadProfile));
    }

    private PayloadProfile getPayloadProfile(Payload... payloads) {
        PayloadProfile payloadProfile = new PayloadProfile();
        ReflectionTestUtils.setField(payloadProfile, "payloads", Set.of(payloads));
        return payloadProfile;
    }

    @Test
    void invalidateCidRegex(@Mock PayloadProfile payloadProfile) {
        Payload payload = getPayload("", MIME_TYPE_VALUE, "(noMatch):([A-Za-z0-9._-])*");
        when(payloadProfile.getPayloads()).thenReturn(Collections.singleton(payload));
        PartInfo partInfo = buildPartInfo("cid:test");

        Assertions.assertThrows(EbMS3Exception.class,
                () -> payloadProfileValidator.validate(userMessage, Collections.singletonList(partInfo), getLegConfiguration(payloadProfile)));
    }

    private Payload getPayload(String name, String mimeType) {
        return getPayload(name, mimeType, PART_HREF);
    }

    private Payload getPayload(String name, String mimeType, String cid) {
        Payload payload = new Payload();
        payload.setName(name);
        payload.setCid(cid);
        payload.setMimeType(mimeType);
        return payload;
    }

}
