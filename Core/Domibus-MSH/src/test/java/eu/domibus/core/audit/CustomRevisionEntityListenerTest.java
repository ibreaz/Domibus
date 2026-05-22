package eu.domibus.core.audit;

import eu.domibus.api.spring.SpringContextProvider;
import eu.domibus.api.util.DatabaseUtil;
import eu.domibus.common.model.configuration.Configuration;
import eu.domibus.core.audit.envers.ModificationType;
import eu.domibus.core.audit.envers.RevisionLog;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationContext;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.hibernate.envers.RevisionType.*;
import static org.junit.jupiter.api.Assertions.*;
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
    @Disabled("EDELIVERY-16641")
    public void newRevisionWithAuthentication(@Mock SecurityContextHolder securityContextHolder, @Mock Authentication authentication) {
        SecurityContextHolder.getContext().getAuthentication();
        when(authentication.getName()).thenReturn("Thomas");
        RevisionLog revision = new RevisionLog();
        customRevisionEntityListener.newRevision(revision);
        assertNotNull(revision.getRevisionDate());
        assertEquals("Thomas", revision.getUserName());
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
    @Disabled("EDELIVERY-16641")
    public void newRevisionWithDatabaseAuthentication(@Mock SecurityContextHolder securityContextHolder,
            @Mock SpringContextProvider springContextProvider,
            @Mock ApplicationContext applicationContext,
            @Mock DatabaseUtil databaseUtil) {
        String databaseUsername = "DatabaseUser";
        SpringContextProvider.getApplicationContext();

        SecurityContextHolder.getContext().getAuthentication();

        when(applicationContext.getBean(DatabaseUtil.DATABASE_USER, DatabaseUtil.class)).thenReturn(databaseUtil);

        when(databaseUtil.getDatabaseUserName()).thenReturn(databaseUsername, null);
        RevisionLog revision = new RevisionLog();
        customRevisionEntityListener.newRevision(revision);
        assertNotNull(revision.getRevisionDate());
        assertEquals(databaseUsername, revision.getUserName());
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
