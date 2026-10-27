package eu.domibus.core.pmode.validation;

import eu.domibus.api.ebms3.MessageExchangePattern;
import eu.domibus.common.model.configuration.Binding;
import eu.domibus.common.model.configuration.Process;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@SuppressWarnings("ResultOfMethodCallIgnored")
class PModeValidationHelperImplTest {

    private PModeValidationHelperImpl pModeValidationHelper;

    @Mock
    Process process;
    @Mock
    Binding binding;

    @BeforeEach
    void setUp() {
        pModeValidationHelper = new PModeValidationHelperImpl();
    }

    @ParameterizedTest(name = "[{index}] ONE_WAY_PULL")
    @EnumSource(
            value = MessageExchangePattern.class,
            names = {"ONE_WAY_PULL"})
    void processIsPull_true() {
        when(process.getMepBinding()).thenReturn(binding);
        when(binding.getValue()).thenReturn(MessageExchangePattern.ONE_WAY_PULL.getUri());
        assertTrue(pModeValidationHelper.isPullProcess(process));
    }

    @ParameterizedTest(name = "[{index}] not ONE_WAY_PULL")
    @EnumSource(
            value = MessageExchangePattern.class,
            names = {"ONE_WAY_PULL"},
            mode = EnumSource.Mode.EXCLUDE)
    void processIsPull_false() {

        when(process.getMepBinding()).thenReturn(binding);

        when(binding.getValue()).thenReturn(MessageExchangePattern.ONE_WAY_PUSH.getUri());

        assertFalse(pModeValidationHelper.isPullProcess(process));
    }

    @Test
    void processIsPull_null() {
        when(process.getMepBinding()).thenReturn(null);
        assertFalse(pModeValidationHelper.isPullProcess(process));
    }
}