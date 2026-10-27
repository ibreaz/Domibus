package eu.domibus.core.audit;

import eu.domibus.api.spring.SpringContextProvider;
import eu.domibus.api.util.DatabaseUtil;
import eu.domibus.common.model.configuration.Configuration;
import eu.domibus.core.audit.envers.ModificationType;
import eu.domibus.core.audit.envers.RevisionLog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationContext;
import org.springframework.security.core.Authentication;
import org.mockito.MockedStatic;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.hibernate.envers.RevisionType.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Thomas Dussart
 * @since 4.0
 */
@SuppressWarnings("unused")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class CustomRevisionEntityListenerTest {

    @InjectMocks
    CustomRevisionEntityListener customRevisionEntityListener;

    @Test
    public void newRevisionWithAuthentication(@Mock Authentication authentication, @Mock SecurityContext securityContext) {
        when(authentication.getName()).thenReturn("Thomas");
        when(securityContext.getAuthentication()).thenReturn(authentication);

        try (MockedStatic<SecurityContextHolder> mockedHolder = mockStatic(SecurityContextHolder.class)) {
            mockedHolder.when(SecurityContextHolder::getContext).thenReturn(securityContext);

            RevisionLog revision = new RevisionLog();
            customRevisionEntityListener.newRevision(revision);

            assertNotNull(revision.getRevisionDate());
            assertEquals("Thomas", revision.getUserName());
        }
    }

    @Test
    public void newRevisionWithNullAuthentication(@Mock SecurityContextHolder securityContextHolder) {
        SecurityContextHolder.getContext().getAuthentication();
        RevisionLog revision = new RevisionLog();
        customRevisionEntityListener.newRevision(revision);
        assertNotNull(revision.getRevisionDate());
        assertNull(revision.getUserName());
    }

    @Test
    public void newRevisionWithDatabaseAuthentication(@Mock ApplicationContext applicationContext,
            @Mock DatabaseUtil databaseUtil,
            @Mock SecurityContext securityContext) {
        String databaseUsername = "DatabaseUser";
        when(securityContext.getAuthentication()).thenReturn(null);
        when(applicationContext.getBean(DatabaseUtil.DATABASE_USER, DatabaseUtil.class)).thenReturn(databaseUtil);
        when(databaseUtil.getDatabaseUserName()).thenReturn(databaseUsername);

        try (MockedStatic<SecurityContextHolder> mockedHolder = mockStatic(SecurityContextHolder.class);
             MockedStatic<SpringContextProvider> mockedProvider = mockStatic(SpringContextProvider.class)) {
            mockedHolder.when(SecurityContextHolder::getContext).thenReturn(securityContext);
            mockedProvider.when(SpringContextProvider::getApplicationContext).thenReturn(applicationContext);

            RevisionLog revision = new RevisionLog();
            customRevisionEntityListener.newRevision(revision);

            assertNotNull(revision.getRevisionDate());
            assertEquals(databaseUsername, revision.getUserName());
        }
    }

    @Test
    public void entityChanged(@Mock RevisionLog revisionEntity) {
        customRevisionEntityListener.entityChanged(Configuration.class, "eu.domibus.common.model.configuration.Configuration", 1, ADD, revisionEntity);
        verify(revisionEntity).addEntityAudit("1", "eu.domibus.common.model.configuration.Configuration", "Pmode", ModificationType.ADD, 0);
    }

    @Test
    public void getModificationType() {

        assertEquals(ModificationType.MOD, customRevisionEntityListener.getModificationType(MOD));
        assertEquals(ModificationType.DEL, customRevisionEntityListener.getModificationType(DEL));
    }

}
