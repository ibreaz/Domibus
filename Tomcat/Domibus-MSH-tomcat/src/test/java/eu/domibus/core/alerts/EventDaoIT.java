package eu.domibus.core.alerts;

import eu.domibus.api.alerts.AlertLevel;
import eu.domibus.core.alerts.dao.EventDao;
import eu.domibus.core.alerts.model.common.AlertStatus;
import eu.domibus.core.alerts.model.common.AlertType;
import eu.domibus.core.alerts.model.common.EventType;
import eu.domibus.core.alerts.model.persist.Alert;
import eu.domibus.core.alerts.model.persist.Event;
import eu.domibus.core.alerts.model.persist.StringEventProperty;
import eu.domibus.test.AbstractIT;
import org.junit.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.annotation.Transactional;

import java.util.Calendar;
import java.util.Date;

import static eu.domibus.core.alerts.model.common.MessageEvent.FROM_PARTY;
import static org.junit.Assert.*;


/**
 * @author G. Maier
 * @since 5.1.10
 */
@Transactional
public class EventDaoIT extends AbstractIT {
    @Configuration
    static class ContextConfiguration {
    }

    @Autowired
    private EventDao eventDao;

    @Test
    public void findWithTypeAndPropertyValue() {
        createEvent("blue_gw");

        Event event = eventDao.findWithTypeAndPropertyValue(EventType.MSG_STATUS_CHANGED, FROM_PARTY.name(), "blue_gw");
        assertNotNull(event);
        assertNotNull(event.toString());
        assertEquals(1, event.getProperties().size());
    }

    @Test
    public void testFindWithTypeAndPropertyValueWhenNotFound() {
        Event event = eventDao.findWithTypeAndPropertyValue(EventType.MSG_STATUS_CHANGED, "abc", "def");
        assertNull(event);
    }

    @Test
    public void testFindWithTypeAndPropertyValueWhenFound() {
        String propertyValue = "someValue";
        String propertyName = "someProperty";

        Event eventDb = buildEvent(propertyValue, propertyName);
        eventDao.create(eventDb);
        
        Event event = eventDao.findWithTypeAndPropertyValue(EventType.MSG_STATUS_CHANGED, propertyName, propertyValue);

        assertEquals(eventDb, event);
    }

    private static Event buildEvent(String propertyValue, String propertyName) {
        Event eventDb = new Event();
        eventDb.setType(EventType.MSG_STATUS_CHANGED);
        eventDb.setReportingTime(Calendar.getInstance().getTime());
        Alert alertDb = new Alert();
        alertDb.setAlertStatus(AlertStatus.FAILED);
        alertDb.setAlertType(AlertType.CERT_EXPIRED);
        alertDb.setMaxAttempts(1);
        alertDb.setAlertLevel(AlertLevel.HIGH);
        alertDb.addEvent(eventDb);
        eventDb.addAlert(alertDb);
        StringEventProperty propertyDb = new StringEventProperty();
        propertyDb.setStringValue(propertyValue);
        eventDb.addProperty(propertyName, propertyDb);
        return eventDb;
    }

    private static StringEventProperty getStringEventProperty(String fromParty) {
        final StringEventProperty from = new StringEventProperty();
        from.setStringValue(fromParty);
        return from;
    }


    private void createEvent(String fromParty) {
        Event event = new Event();

        event.addProperty(FROM_PARTY.name(), getStringEventProperty(fromParty));
        event.setType(EventType.MSG_STATUS_CHANGED);
        event.setReportingTime(new Date());

        eventDao.create(event);
    }
}
