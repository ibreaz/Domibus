package eu.domibus.core.alerts.job;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.alerts.AlertLevel;
import eu.domibus.core.alerts.job.AlertCleanerJob;
import eu.domibus.core.alerts.model.common.AlertStatus;
import eu.domibus.core.alerts.model.common.AlertType;
import eu.domibus.core.alerts.model.common.EventType;
import eu.domibus.core.alerts.model.persist.Alert;
import eu.domibus.core.alerts.model.persist.DateEventProperty;
import eu.domibus.core.alerts.model.persist.Event;
import eu.domibus.core.alerts.model.persist.StringEventProperty;
import eu.domibus.test.AbstractIT;
import org.junit.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import static org.junit.Assert.assertEquals;

/**
 * @author G. Maier
 * @since 5.1.11
 */
@Transactional
public class AlertCleanerJobIT extends AbstractTomcatTestIT {

    private static final int BATCH_SIZE = 5;

    private static final String STRING_PROPERTY_KEY = "STRING_KEY";

    private static final String DATE_PROPERTY_KEY = "DATE_KEY";

    @Autowired
    private ApplicationContext applicationContext;

    private final List<Long> recentEventIds = new ArrayList<>();

    private final List<Long> recentAlertIds = new ArrayList<>();

    private final List<Long> oldEventIds = new ArrayList<>();

    private final List<Long> oldAlertIds = new ArrayList<>();

    @Test
    public void testExecuteJobCascadesOnBulkDelete() {
        persistRecentBatch();
        persistOldBatch();

        AlertCleanerJob alertCleanerJob = new AlertCleanerJob();
        applicationContext.getAutowireCapableBeanFactory().autowireBean(alertCleanerJob);
        alertCleanerJob.executeJob(null, null);
        em.flush();
        em.clear();

        assertOldBatchDeleted();
        assertRecentBatchKept();
    }

    private void persistRecentBatch() {
        for (int i = 0; i < BATCH_SIZE; i++) {
            Event event = createEventWithAlertAndProperties("recent-" + i);
            em.persist(event);
            recentEventIds.add(event.getEntityId());
            recentAlertIds.add(event.getAlerts().iterator().next().getEntityId());
        }
        em.flush();
    }

    private void persistOldBatch() {
        for (int i = 0; i < BATCH_SIZE; i++) {
            Event event = createEventWithAlertAndProperties("old-" + i);
            em.persist(event);
            oldEventIds.add(event.getEntityId());
            oldAlertIds.add(event.getAlerts().iterator().next().getEntityId());
        }
        em.flush();
        backdateOldBatch();
    }

    private void backdateOldBatch() {
        Date oneYearAgo = Date.from(ZonedDateTime.now(ZoneOffset.UTC).minusYears(1).toInstant());
        backdateCreationTime("Event", oldEventIds, oneYearAgo);
        backdateCreationTime("Alert", oldAlertIds, oneYearAgo);
        em.flush();
        em.clear();
    }

    private void backdateCreationTime(String entityName, List<Long> ids, Date creationTime) {
        em.createQuery("UPDATE " + entityName + " e SET e.creationTime = :creationTime WHERE e.entityId IN (:ids)")
                .setParameter("creationTime", creationTime)
                .setParameter("ids", ids)
                .executeUpdate();
    }

    private void assertOldBatchDeleted() {
        assertEquals(0, countRows("Event", "entityId", oldEventIds));
        assertEquals(0, countRows("Alert", "entityId", oldAlertIds));
        assertEquals(0, countRows("AbstractEventProperty", "event.entityId", oldEventIds));
    }

    private void assertRecentBatchKept() {
        assertEquals(BATCH_SIZE, countRows("Event", "entityId", recentEventIds));
        assertEquals(BATCH_SIZE, countRows("Alert", "entityId", recentAlertIds));
        assertEquals(BATCH_SIZE * 2, countRows("AbstractEventProperty", "event.entityId", recentEventIds));
    }

    private int countRows(String entityName, String field, List<Long> ids) {
        Number count = (Number) em.createQuery(
                        "SELECT COUNT(e) FROM " + entityName + " e WHERE e." + field + " IN (:ids)")
                .setParameter("ids", ids)
                .getSingleResult();
        return count.intValue();
    }

    private Event createEventWithAlertAndProperties(String propertyValue) {
        Event event = new Event();
        event.setType(EventType.MSG_STATUS_CHANGED);
        event.setReportingTime(new Date());

        Alert alert = new Alert();
        alert.setAlertStatus(AlertStatus.SUCCESS);
        alert.setAlertType(AlertType.MSG_STATUS_CHANGED);
        alert.setAlertLevel(AlertLevel.MEDIUM);
        alert.setMaxAttempts(1);
        alert.setReportingTime(new Date());
        alert.addEvent(event);
        event.addAlert(alert);

        StringEventProperty stringEventProperty = new StringEventProperty();
        stringEventProperty.setStringValue(propertyValue);
        event.addProperty(STRING_PROPERTY_KEY, stringEventProperty);

        DateEventProperty dateEventProperty = new DateEventProperty();
        dateEventProperty.setDateValue(new Date());
        event.addProperty(DATE_PROPERTY_KEY, dateEventProperty);

        return event;
    }
}
