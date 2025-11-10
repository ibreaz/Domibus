package eu.domibus.core.alerts.service;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.alerts.AlertLevel;
import eu.domibus.core.alerts.dao.AlertDao;
import eu.domibus.core.alerts.dao.EventDao;
import eu.domibus.core.alerts.model.common.AlertStatus;
import eu.domibus.core.alerts.model.common.AlertType;
import eu.domibus.core.alerts.model.common.EventType;
import eu.domibus.core.alerts.model.service.Alert;
import eu.domibus.core.alerts.model.service.Event;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Date;
import java.util.HashSet;
import java.util.Set;

/**
 * @author François Gautier
 * @since 5.2
 */
class AlertServiceImplIT extends AbstractTomcatTestIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(AlertServiceImplIT.class);

    @Autowired
    private AlertServiceImpl alertService;

    @Autowired
    private AlertDao alertDao;

    @Autowired
    private EventDao eventDao;

    @Test
    void handleAlertStatus_reprogramme() {
        eu.domibus.core.alerts.model.persist.Alert a = getAndSaveAlert();
        Alert a2 = getAlert(a.getEntityId());
        alertService.handleAlertStatus(a2);

        alertDao.delete(a);
    }

    private eu.domibus.core.alerts.model.persist.Alert getAndSaveAlert() {
        eu.domibus.core.alerts.model.persist.Alert a = new eu.domibus.core.alerts.model.persist.Alert();
        a.setAlertLevel(AlertLevel.HIGH);
        a.setAlertStatus(AlertStatus.FAILED);
        a.setAlertType(AlertType.PASSWORD_EXPIRED);
        a.setAttempts(1);
        a.setMaxAttempts(10);
        a.setReportingTime(new Date());
        Set<eu.domibus.core.alerts.model.persist.Event> events = new HashSet<>();
        eu.domibus.core.alerts.model.persist.Event e = new eu.domibus.core.alerts.model.persist.Event();
        e.setType(EventType.PASSWORD_EXPIRED);
        e.setReportingTime(new Date());
        events.add(e);
        a.setEvents(events);
        eventDao.create(e);
        alertDao.create(a);
        return a;
    }

    private Alert getAlert(long entityId) {
        Alert a = new Alert();
        a.setEntityId(entityId);
        a.setAlertLevel(AlertLevel.HIGH);
        a.setAlertStatus(AlertStatus.FAILED);
        a.setAlertType(AlertType.PASSWORD_EXPIRED);
        Set<Event> events = new HashSet<>();
        events.add(new Event());
        a.setEvents(events);
        return a;
    }
}
