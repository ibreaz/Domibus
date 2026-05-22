package eu.domibus.ext.rest;

import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.ext.domain.PluginUserDTO;
import eu.domibus.ext.exceptions.PluginUserExtServiceException;
import eu.domibus.ext.rest.error.ExtExceptionHelper;
import eu.domibus.ext.services.PluginUserExtService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PluginUserExtResourceTest {

    @InjectMocks
    PluginUserExtResource pluginUserExtResource;

    @Mock
    PluginUserExtService pluginUserExtService;

    @Mock
    ExtExceptionHelper extExceptionHelper;

    @Test
    public void testCreatePluginUser(@Mock PluginUserDTO pluginUserDTO) {
        String userName = "testUserName";
        when(pluginUserDTO.getUserName()).thenReturn(userName);

        pluginUserExtResource.createPluginUser(pluginUserDTO);
        verify(pluginUserExtService).createPluginUser(pluginUserDTO);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    void testCreatePluginUserErrorHandler(@Mock PluginUserDTO pluginUserDTO) {
        DomibusCoreException domibusCoreException = new DomibusCoreException("Test error message.");
//        when(pluginUserExtService.createPluginUser(pluginUserDTO)).thenThrow(domibusCoreException);

        Assertions.assertThrows(PluginUserExtServiceException. class, () -> pluginUserExtResource.createPluginUser(pluginUserDTO));
    }
}
