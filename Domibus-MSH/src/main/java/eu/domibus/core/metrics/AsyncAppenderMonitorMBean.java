package eu.domibus.core.metrics;

public interface AsyncAppenderMonitorMBean {

    int getQueueSize();
    int getQueueCapacity();
    int getRemainingCapacity();

    long getTotalAppendedCount();
    long getSoftDroppedCount();
    long getHardDroppedCount();
    long getBlockingOnQueueFullCount();

}