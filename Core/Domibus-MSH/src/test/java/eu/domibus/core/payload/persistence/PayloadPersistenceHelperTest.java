package eu.domibus.core.payload.persistence;

import eu.domibus.api.model.PartInfo;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.payload.encryption.PayloadEncryptionService;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.common.model.configuration.PayloadProfile;
import eu.domibus.common.model.configuration.LegConfiguration;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.when;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * @author Catalin Enache
 * @since 4.2
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
class PayloadPersistenceHelperTest {

    @InjectMocks
    PayloadPersistenceHelper payloadPersistenceHelper;

    @Mock
    protected DomainContextProvider domainContextProvider;

    @Mock
    protected DomibusConfigurationService domibusConfigurationService;

    @Mock
    protected PayloadEncryptionService payloadEncryptionService;

    @Mock
    protected eu.domibus.api.util.TsidUtil tsidUtil;

    @Test
    void testValidatePayloadSize_PayloadSizeGreater_noMaxSize(
            final @Mock LegConfiguration legConfiguration) {
        final int partInfoLength = 100000;
        final String payloadProfileName = "testProfile";

        payloadPersistenceHelper.validatePayloadSize(legConfiguration, partInfoLength, false);

    }

    @Test
    void testValidatePayloadSize_PayloadSizeGreater_ExpectedException(
            final @Mock LegConfiguration legConfiguration,
            final @Mock PayloadProfile payloadProfile) {
        final int partInfoLength = 100000;
        final long payloadProfileMaxSize = 40L;
        final String payloadProfileName = "testProfile";
        when(legConfiguration.getPayloadProfile()).thenReturn(payloadProfile);
        when(payloadProfile.getName()).thenReturn(payloadProfileName);
        when(payloadProfile.getMaxSize()).thenReturn(payloadProfileMaxSize);

        InvalidPayloadSizeException e = assertThrows(InvalidPayloadSizeException.class,
                () -> payloadPersistenceHelper.validatePayloadSize(legConfiguration, partInfoLength, false));
        Assertions.assertEquals("[DOM_007]:Payload size [98 kb] is greater than the maximum value defined [" + payloadProfileMaxSize + " kb] for profile [" + payloadProfileName + "]",
                e.getMessage());
    }
}
