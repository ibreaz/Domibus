package eu.domibus.core.message;

import eu.domibus.SpringTestConfiguration;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.DateUtil;
import eu.domibus.api.util.TsidUtil;
import eu.domibus.core.message.dictionary.ActionDao;
import eu.domibus.core.message.dictionary.MpcDictionaryService;
import eu.domibus.core.message.dictionary.MshRoleDao;
import eu.domibus.core.message.dictionary.NotificationStatusDao;
import eu.domibus.core.message.dictionary.PartyIdDao;
import eu.domibus.core.message.dictionary.ServiceDao;
import eu.domibus.core.scheduler.ReprogrammableService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Core Integration Test for {@link UserMessageLogInfoFilter} HQL query generation.
 * Verifies HQL WITH clause for property outer joins when originalSender and finalRecipient
 * are requested in grid fields or filtered with/without filter parameters.
 *
 * @author Ion Perpegel
 * @since 5.2
 */
@ExtendWith(SpringExtension.class)
public class UserMessageLogInfoFilterTestIT {

    @Configuration
    @Import({SpringTestConfiguration.class})
    static class SpringConfig {

        @Bean
        public UserMessageLogInfoFilter userMessageLogInfoFilter() {
            return new UserMessageLogInfoFilter();
        }

        @Bean
        public DateUtil dateUtil() {
            return Mockito.mock(DateUtil.class);
        }

        @Bean
        public ReprogrammableService reprogrammableService() {
            return Mockito.mock(ReprogrammableService.class);
        }

        @Bean
        public MpcDictionaryService mpcDictionaryService() {
            return Mockito.mock(MpcDictionaryService.class);
        }

        @Bean
        public MessageStatusDao messageStatusDao() {
            return Mockito.mock(MessageStatusDao.class);
        }

        @Bean
        public NotificationStatusDao notificationStatusDao() {
            return Mockito.mock(NotificationStatusDao.class);
        }

        @Bean
        public MshRoleDao mshRoleDao() {
            return Mockito.mock(MshRoleDao.class);
        }

        @Bean
        public ServiceDao serviceDao() {
            return Mockito.mock(ServiceDao.class);
        }

        @Bean
        public PartyIdDao partyIdDao() {
            return Mockito.mock(PartyIdDao.class);
        }

        @Bean
        public ActionDao actionDao() {
            return Mockito.mock(ActionDao.class);
        }

        @Bean
        public TsidUtil tsidUtil() {
            return Mockito.mock(TsidUtil.class);
        }

        @Bean
        public DomainContextProvider domainContextProvider() {
            return Mockito.mock(DomainContextProvider.class);
        }

        @Bean
        public DomibusPropertyProvider domibusPropertyProvider() {
            return Mockito.mock(DomibusPropertyProvider.class);
        }

        @Bean(name = "domibusEM")
        public jakarta.persistence.EntityManagerFactory entityManagerFactory() {
            jakarta.persistence.EntityManagerFactory emf = Mockito.mock(jakarta.persistence.EntityManagerFactory.class);
            jakarta.persistence.EntityManager em = Mockito.mock(jakarta.persistence.EntityManager.class);
            Mockito.when(emf.createEntityManager()).thenReturn(em);
            return emf;
        }
    }

    @Autowired
    private UserMessageLogInfoFilter userMessageLogInfoFilter;

    @Test
    public void testGetFilterMessageLogQuery_WithoutOriginalSenderFilterParam_OnlyRequestedInFields() {
        Map<String, Object> emptyFilters = Collections.emptyMap();
        List<String> requestedFields = Arrays.asList("originalSender", "finalRecipient");

        String query = userMessageLogInfoFilter.getFilterMessageLogQuery("entityId", true, emptyFilters, requestedFields);

        Assertions.assertNotNull(query, "Generated HQL query should not be null");

        // 1. Verify that outer LEFT JOINs use the HQL WITH clause for property name constraints
        Assertions.assertTrue(query.contains("left join message.messageProperties propsFrom with propsFrom.name = 'originalSender'"),
                "propsFrom join must use HQL WITH clause");
        Assertions.assertTrue(query.contains("left join message.messageProperties propsTo with propsTo.name = 'finalRecipient'"),
                "propsTo join must use HQL WITH clause");

        // 2. Verify that WHERE clause does NOT contain propsFrom.name or propsTo.name constraints
        String whereClause = query.contains("where") ? query.substring(query.indexOf("where")) : "";
        Assertions.assertFalse(whereClause.contains("propsFrom.name"),
                "WHERE clause must not contain propsFrom.name when filter parameter is omitted");
        Assertions.assertFalse(whereClause.contains("propsTo.name"),
                "WHERE clause must not contain propsTo.name when filter parameter is omitted");
    }

    @Test
    public void testGetFilterMessageLogQuery_WithOriginalSenderFilterParam() {
        Map<String, Object> filters = Collections.singletonMap("originalSender", "urn:oasis:names:tc:ebcore:partyid-type:unregistered:C1");
        List<String> requestedFields = Arrays.asList("originalSender", "finalRecipient");

        String query = userMessageLogInfoFilter.getFilterMessageLogQuery("entityId", true, filters, requestedFields);

        // 1. Verify WITH clause on LEFT JOIN
        Assertions.assertTrue(query.contains("left join message.messageProperties propsFrom with propsFrom.name = 'originalSender'"),
                "propsFrom join must use WITH clause for property name");

        // 2. Verify WHERE clause filters by value parameter propsFrom.value = :originalSender
        String whereClause = query.contains("where") ? query.substring(query.indexOf("where")) : "";
        Assertions.assertTrue(whereClause.contains("propsFrom.value = :originalSender"),
                "WHERE clause should filter by originalSender value parameter when filter is passed");
        Assertions.assertFalse(whereClause.contains("propsFrom.name = 'originalSender'"),
                "WHERE clause must not contain propsFrom.name = 'originalSender'");
    }

    @Test
    public void testGetFilterMessageLogQuery_NeitherFilterNorFieldRequested() {
        Map<String, Object> emptyFilters = Collections.emptyMap();
        List<String> requestedFields = Collections.singletonList("messageId");

        String query = userMessageLogInfoFilter.getFilterMessageLogQuery("entityId", true, emptyFilters, requestedFields);

        // Verify propsFrom join is omitted entirely when originalSender is not filtered and not projected
        Assertions.assertFalse(query.contains("propsFrom"),
                "propsFrom join should be omitted when originalSender is neither filtered nor requested in fields");
    }
}
