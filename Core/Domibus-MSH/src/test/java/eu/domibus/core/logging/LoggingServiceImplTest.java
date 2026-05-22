package eu.domibus.core.logging;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import eu.domibus.api.cluster.SignalService;
import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.converter.DomibusCoreMapper;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.reflect.FieldUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

import static eu.domibus.core.logging.LoggingServiceImpl.PREFIX_CLASS_;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.*;

/**
 * @author Catalin Enache
 * @since 4.1
 */
@SuppressWarnings({"ResultOfMethodCallIgnored", "unused", "UnusedAssignment"})
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class LoggingServiceImplTest {

    @Mock
    protected DomibusCoreMapper coreMapper;

    @Mock
    protected DomibusConfigurationService domibusConfigurationService;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    protected SignalService signalService;

    @InjectMocks
    LoggingServiceImpl loggingService;

    @Test
    @Disabled("EDELIVERY-16641")
    public void testSetLoggingLevel_LevelNotNull_LoggerLevelSet() {
        final String name = "eu.domibus";
        final String level = "INFO";

        LoggerContext loggerContext = (LoggerContext) LoggerFactory.getILoggerFactory();

        when(loggingService.toLevel(level)).thenReturn(Level.DEBUG);

        //tested method
        loggingService.setLoggingLevel(name, level);

        Assertions.assertEquals(Level.DEBUG, loggerContext.getLogger(name).getLevel());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testSetLoggingLevel_LevelIsRoot_LoggerLevelSet() {
        final String name = "root";
        final String level = "INFO";

        LoggerContext loggerContext = (LoggerContext) LoggerFactory.getILoggerFactory();

        when(loggingService.toLevel(level)).thenReturn(Level.INFO);

        //tested method
        loggingService.setLoggingLevel(name, level);

        Assertions.assertEquals(Level.INFO, loggerContext.getLogger(Logger.ROOT_LOGGER_NAME).getLevel());
    }

    @Test
    public void testSetLoggingLevel_LevelNotRecognized_ExceptionThrown() {
        final String name = "eu.domibus";
        final String level = "BLA";

        try {
            //tested method
            loggingService.setLoggingLevel(name, level);
            Assertions.fail("LoggingException expected");
        } catch (LoggingException le) {
            Assertions.assertEquals(DomibusCoreErrorCode.DOM_001, le.getError());
            Assertions.assertTrue(le.getMessage().contains("Not a known log level"));
        }
    }


    @Test
    @Disabled("EDELIVERY-16641")
    public void testSignalSetLoggingLevel_NoException_MessageSent() {
        final String name = "eu.domibus";
        final String level = "INFO";


        //tested method
        loggingService.signalSetLoggingLevel(name, level);
        String actualName, actualLevel;
        verify(signalService).signalLoggingSetLevel(actualName = any(), actualLevel = any());
        Assertions.assertEquals(name, actualName);
        Assertions.assertEquals(level, actualLevel);
    }


    @Test
    @Disabled("EDELIVERY-16641")
    public void testSignalSetLoggingLevel_ExceptionThrown_MessageNotSent() {
        final String name = "eu.domibus";
        final String level = "INFO";
//        when(signalService.signalLoggingSetLevel(name, level)).thenThrow(new LoggingException("Error while sending topic message for setting logging level"));

        try {
            //tested method
            loggingService.signalSetLoggingLevel(name, level);
            Assertions.fail("LoggingException expected");
        } catch (LoggingException le) {
            Assertions.assertEquals(DomibusCoreErrorCode.DOM_001, le.getError());
            Assertions.assertTrue(le.getMessage().contains("Error while sending topic message for setting logging level"));
        }
    }

    @Test
    public void testGetLoggingLevel_LoggerNameExact_ListReturned() {
        final String name = "eu.domibus";
        final boolean showClasses = false;

        //tested method
        List<LoggingEntry> loggingEntries = loggingService.getLoggingLevel(name, showClasses);

        Assertions.assertTrue(CollectionUtils.isNotEmpty(loggingEntries));
        Assertions.assertTrue(loggingEntries.get(0).getName().startsWith(name));
    }

    @Test
    public void testGetLoggingLevel_LoggerNameContainsWith_ListReturned() {
        final String name = "omibu";
        final boolean showClasses = false;

        //tested method
        List<LoggingEntry> loggingEntries = loggingService.getLoggingLevel(name, showClasses);

        Assertions.assertTrue(CollectionUtils.isNotEmpty(loggingEntries));
        Assertions.assertTrue(loggingEntries.get(0).getName().contains("domibus"));
    }

    @Test
    public void testGetLoggingLevel_ClassNotPresentInList() {

        List<LoggingEntry> loggingEntries = loggingService.getLoggingLevel("eu.domibus", true);
        List<LoggingEntry> loggingEntries2 = loggingService.getLoggingLevel("class", true);

        Predicate<LoggingEntry> findEntriesBeginWithClassPredicate = loggingEntry -> loggingEntry.getName().startsWith(PREFIX_CLASS_);
        Assertions.assertEquals(0, loggingEntries.stream().filter(findEntriesBeginWithClassPredicate).count(), "No logger entries should start with 'class '.");
        Assertions.assertEquals(0, loggingEntries2.stream().filter(findEntriesBeginWithClassPredicate).count(), "No logger entries should start with 'class '.");
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testResetLogging(final @Mock LogbackLoggingConfigurator logbackLoggingConfigurator) {

        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        String domibusConfigLocation = "/home";

        LogbackLoggingConfigurator log = new LogbackLoggingConfigurator(domibusConfigLocation, false);

        log.getLoggingConfigurationFile();

        when(domibusConfigurationService.getConfigLocation()).thenReturn(domibusConfigLocation, Objects.requireNonNull(this.getClass().getResource("/logback-test.xml")).getPath());

        //tested method
        loggingService.resetLogging();
        Assertions.assertEquals(Level.WARN, context.getLogger("org.apache.cxf").getLevel());

    }


    @Test
    public void testSignalResetLogging_NoException_MessageSent() {

        //tested method
        loggingService.signalResetLogging();
        verify(signalService).signalLoggingReset();
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testSignalLoggingReset_ExceptionThrown_MessageNotSent() {

//        when(signalService.signalLoggingReset()).thenThrow(new LoggingException("Error while sending topic message for logging reset"));

        try {
            //tested method
            loggingService.signalResetLogging();
            Assertions.fail("LoggingException expected");
        } catch (LoggingException le) {
            Assertions.assertEquals(DomibusCoreErrorCode.DOM_001, le.getError());
            Assertions.assertTrue(le.getMessage().contains("Error while sending topic message for logging reset"));
        }
    }

    @Test
    public void testToLevel() {
        String level = "ALL";
        Assertions.assertEquals(Level.ALL, loggingService.toLevel(level));

        level = "TRACE";
        Assertions.assertEquals(Level.TRACE, loggingService.toLevel(level));

        level = "DEBUG";
        Assertions.assertEquals(Level.DEBUG, loggingService.toLevel(level));

        level = "INFO";
        Assertions.assertEquals(Level.INFO, loggingService.toLevel(level));

        level = "ERROR";
        Assertions.assertEquals(Level.ERROR, loggingService.toLevel(level));

        level = "ALL";
        Assertions.assertEquals(Level.ALL, loggingService.toLevel(level));

        try {
            loggingService.toLevel(null);
            Assertions.fail("LoggingException expected");
        } catch (LoggingException le) {
            Assertions.assertEquals(DomibusCoreErrorCode.DOM_001, le.getError());
        }

        try {
            loggingService.toLevel("BLABLA");
            Assertions.fail("LoggingException expected");
        } catch (LoggingException le) {
            Assertions.assertEquals(DomibusCoreErrorCode.DOM_001, le.getError());
        }

    }

    /**
     * Testing that presence of inner class loggers will be caught for main class and will not impact other loggers at packge level.
     * If packge is supplied - expect true
     * if main class with child loggers due to inner class is supplied - expect false
     */
    @Test
    @Disabled("EDELIVERY-16641")
    public void addChildLoggers_PresenceOfInnerClassReturnFalse(@Mock Logger packageLogger, @Mock Logger mainClassLogger, @Mock Logger innerClassLogger) {
        try (MockedStatic mockStaticFieldUtils = mockStatic(FieldUtils.class)) {
            mockStaticFieldUtils.when(() -> FieldUtils.readField(nullable(Object.class), nullable(String.class), anyBoolean())).thenAnswer(invocation -> {
                Object target = invocation.getArgument(0);
                String fieldName = invocation.getArgument(1);
//                if ("childrenList".equalsIgnoreCase(fieldName) && (target instanceof Logger)) {
//                    if (packageLoggerName.equalsIgnoreCase(((Logger) target).getName())) {
//                        return packageChildLoggers;
//                    }
//                    if (mainClassLoggerName.equalsIgnoreCase(((Logger) target).getName())) {
//                        return mainClassChildLoggers;
//                    }
//                    if (innerClassLoggerName.equalsIgnoreCase(((Logger) target).getName())) {
//                        return innerClassChildLoggers;
//                    }
//                }
                ;
                return null;
            });
            mockStaticFieldUtils.when(() -> FieldUtils.writeStaticField(nullable(java.lang.reflect.Field.class), nullable(Object.class), anyBoolean())).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.writeStaticField(nullable(java.lang.reflect.Field.class), nullable(Object.class))).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.writeStaticField(nullable(java.lang.Class.class), nullable(String.class), nullable(Object.class), anyBoolean())).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.writeStaticField(nullable(java.lang.Class.class), nullable(String.class), nullable(Object.class))).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.writeField(nullable(Object.class), nullable(String.class), nullable(Object.class), anyBoolean())).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.writeField(nullable(Object.class), nullable(String.class), nullable(Object.class))).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.writeField(nullable(java.lang.reflect.Field.class), nullable(Object.class), nullable(Object.class), anyBoolean())).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.writeField(nullable(java.lang.reflect.Field.class), nullable(Object.class), nullable(Object.class))).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.writeDeclaredStaticField(nullable(java.lang.Class.class), nullable(String.class), nullable(Object.class), anyBoolean())).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.writeDeclaredStaticField(nullable(java.lang.Class.class), nullable(String.class), nullable(Object.class))).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.writeDeclaredField(nullable(Object.class), nullable(String.class), nullable(Object.class), anyBoolean())).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.writeDeclaredField(nullable(Object.class), nullable(String.class), nullable(Object.class))).thenCallRealMethod();
//            mockStaticFieldUtils.when(() -> FieldUtils.setAccessible(nullable(java.lang.reflect.Field.class), anyBoolean())).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.removeFinalModifier(nullable(java.lang.reflect.Field.class), anyBoolean())).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.removeFinalModifier(nullable(java.lang.reflect.Field.class))).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.readStaticField(nullable(java.lang.reflect.Field.class), anyBoolean())).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.readStaticField(nullable(java.lang.reflect.Field.class))).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.readStaticField(nullable(java.lang.Class.class), nullable(String.class), anyBoolean())).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.readStaticField(nullable(java.lang.Class.class), nullable(String.class))).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.readField(nullable(Object.class), nullable(String.class))).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.readField(nullable(java.lang.reflect.Field.class), nullable(Object.class), anyBoolean())).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.readField(nullable(java.lang.reflect.Field.class), nullable(Object.class))).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.readDeclaredStaticField(nullable(java.lang.Class.class), nullable(String.class), anyBoolean())).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.readDeclaredStaticField(nullable(java.lang.Class.class), nullable(String.class))).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.readDeclaredField(nullable(Object.class), nullable(String.class), anyBoolean())).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.readDeclaredField(nullable(Object.class), nullable(String.class))).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.getFieldsWithAnnotation(nullable(java.lang.Class.class), nullable(java.lang.Class.class))).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.getFieldsListWithAnnotation(nullable(java.lang.Class.class), nullable(java.lang.Class.class))).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.getField(nullable(java.lang.Class.class), nullable(String.class), anyBoolean())).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.getField(nullable(java.lang.Class.class), nullable(String.class))).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.getDeclaredField(nullable(java.lang.Class.class), nullable(String.class), anyBoolean())).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.getDeclaredField(nullable(java.lang.Class.class), nullable(String.class))).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.getAllFieldsList(nullable(java.lang.Class.class))).thenCallRealMethod();
            mockStaticFieldUtils.when(() -> FieldUtils.getAllFields(nullable(java.lang.Class.class))).thenCallRealMethod();

            final List<Logger> innerClassChildLoggers = new ArrayList<>();

            final List<Logger> mainClassChildLoggers = new ArrayList<>();
            mainClassChildLoggers.add(innerClassLogger);

            final List<Logger> packageChildLoggers = new ArrayList<>();
            packageChildLoggers.add(mainClassLogger);
            packageChildLoggers.addAll(mainClassChildLoggers);

            final String packageLoggerName = "org.springframework.security.config.annotation.authentication.configuration";
            final String mainClassLoggerName = "org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration";
            final String innerClassLoggerName = "org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration$EnableGlobalAuthenticationAutowiredConfigurer";

            when(packageLogger.getName()).thenReturn(packageLoggerName);

            when(mainClassLogger.getName()).thenReturn(mainClassLoggerName);

            when(innerClassLogger.getName()).thenReturn(innerClassLoggerName);

            Assertions.assertFalse(loggingService.addChildLoggers(mainClassLogger, false), "Main Class having child loggers due to inner class should return false");
            Assertions.assertTrue(loggingService.addChildLoggers(packageLogger, false), "Package having child loggers due to main classes should return true");
            Assertions.assertFalse(loggingService.addChildLoggers(innerClassLogger, false), "Inner Class having no child loggers should return false");
            Assertions.assertTrue(loggingService.addChildLoggers(innerClassLogger, true), "ShowClasses being enabled should always return true");
        }
    }
}
