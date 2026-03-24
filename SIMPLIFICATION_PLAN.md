# Simplification Plan — Keep TestUDQResource Working

## Goal

Strip the project to the minimum needed to keep `TestUDQResource` working and deployable on WebLogic,
while still producing the same 3 artefacts from:

```
mvn clean install -Pweblogic -Pdatabase -Psample-configuration -Pdistribution -DskipITs=true -DskipTests=true
```

**Artefacts produced (unchanged):**
- `domibus-msh-distribution-5.1.9-HF1-SNAPSHOT-weblogic-war.zip`
- `domibus-msh-distribution-5.1.9-HF1-SNAPSHOT-weblogic-configuration.zip`
- `domibus-msh-distribution-5.1.9-HF1-SNAPSHOT-sample-configuration-and-testing.zip`

---

## What TestUDQResource Actually Needs

`TestUDQResource` has exactly 4 Spring-injected dependencies:

| Bean type | Qualifier | Currently provided by |
|---|---|---|
| `JMSManager` | *(by type)* | `domibus-MSH` — needs simplification |
| `ConnectionFactory` | `DOMIBUS_JMS_CONNECTION_FACTORY` | `DomibusJMSWebLogicQueueConfiguration` ✅ |
| `JndiDestinationResolver` | `internalDestinationResolver` | `DomibusJMSWebLogicQueueConfiguration` ✅ |
| `SchedulingTaskExecutor` | `DOMIBUS_TASK_EXECUTOR_BEAN_NAME` | `WebLogicTaskExecutorConfiguration` ✅ |

The two Weblogic sub-modules (`domibus-msh-jms-weblogic`, `domibus-msh-taskexecutor-weblogic`) are already lean.
The only module that needs to be stripped is **`domibus-MSH`** (currently 1 081 Java files).

---

## Modules — What Changes and What Stays

| Module | Action |
|---|---|
| `domibus-MSH` | **Strip** — replace with minimal classes (see steps below) |
| `domibus-MSH-api` | Keep as-is (provides `JMSManager` interface, `JmsMessage`) |
| `domibus-msh-jms-spi` | Keep as-is |
| `domibus-msh-jms-spi-helper` | Keep as-is |
| `domibus-msh-jms-weblogic` | Keep as-is |
| `domibus-msh-taskexecutor-weblogic` | Keep as-is |
| `domibus-MSH-weblogic-common` | Keep as-is |
| `domibus-MSH-weblogic` | Keep as-is (WAR packaging) |
| `domibus-msh-distribution` | Keep as-is (assembly descriptors unchanged) |
| `domibus-logging` | Keep as-is |
| `domibus-ext-model` | Keep as-is |

---

## Step-by-Step Plan

### Step 1 — Create `MinimalJMSManager` in `domibus-MSH`

`TestUDQResource` calls only one method: `jmsManager.sendMessageToQueue(message, queueName)`.
Create a minimal implementation that delegates to the `JmsTemplate` bean (`"jmsSender"`) already
provided by `DomibusJMSWebLogicConfiguration`:

**File:** `Core/Domibus-MSH/src/main/java/eu/domibus/core/jms/MinimalJMSManager.java`

```java
package eu.domibus.core.jms;

import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.jms.JmsMessage;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.stereotype.Service;

@Service
public class MinimalJMSManager implements JMSManager {

    private final JmsTemplate jmsSender;

    public MinimalJMSManager(@Qualifier("jmsSender") JmsTemplate jmsSender) {
        this.jmsSender = jmsSender;
    }

    @Override
    public void sendMessageToQueue(JmsMessage message, String destination) {
        jmsSender.send(destination, session ->
                session.createTextMessage(message.getContent()));
    }

    // All other JMSManager interface methods are not called by TestUDQResource.
    // Implement them as stubs (throw UnsupportedOperationException or return null/empty).
}
```

---

### Step 2 — Create `MinimalRootConfiguration` in `domibus-MSH`

Replace `DomibusRootConfiguration` (which pulls in Hibernate, security, alerts, earchive, ebms3, …)
with a minimal Spring root configuration that imports only the three Weblogic config classes:

**File:** `Core/Domibus-MSH/src/main/java/eu/domibus/core/spring/MinimalRootConfiguration.java`

```java
package eu.domibus.core.spring;

import eu.domibus.jms.weblogic.DomibusJMSWebLogicConfiguration;
import eu.domibus.jms.weblogic.DomibusJMSWebLogicQueueConfiguration;
import eu.domibus.taskexecutor.weblogic.WebLogicTaskExecutorConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration
@Import({
    DomibusJMSWebLogicConfiguration.class,
    DomibusJMSWebLogicQueueConfiguration.class,
    WebLogicTaskExecutorConfiguration.class
})
public class MinimalRootConfiguration {
}
```

> **Note:** `DomibusJMSWebLogicQueueConfiguration` injects `DomibusPropertyProvider` to read the
> JMS session cache size. Provide a minimal `DomibusPropertyProvider` bean that returns a hardcoded
> default (e.g. `1`) for `DOMIBUS_JMS_CONNECTION_FACTORY_SESSION_CACHE_SIZE`, or fork the queue
> configuration class and hardcode the value directly.

---

### Step 3 — Create `MinimalWebConfiguration` in `domibus-MSH`

Replace `DomibusWebConfiguration` (which scans all `eu.domibus.web.*` packages and registers
interceptors, security, Jackson converters, etc.) with a minimal dispatcher configuration that
only registers `TestUDQResource`:

**File:** `Core/Domibus-MSH/src/main/java/eu/domibus/web/spring/MinimalWebConfiguration.java`

```java
package eu.domibus.web.spring;

import eu.domibus.web.rest.TestUDQResource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@EnableWebMvc
@Configuration
public class MinimalWebConfiguration implements WebMvcConfigurer {

    @Bean
    public TestUDQResource testUDQResource() {
        return new TestUDQResource();
    }
}
```

---

### Step 4 — Simplify `DomibusApplicationInitializer`

In `DomibusApplicationInitializer.onStartup()`, replace the root and dispatcher context
registrations and remove unneeded infrastructure (CXF servlet, metrics, security filter, plugin
classloader):

```java
// Root context — use minimal config
rootContext.register(MinimalRootConfiguration.class);

// Dispatcher context — use minimal web config
dispatcherContext.register(MinimalWebConfiguration.class);
```

Remove or comment out:
- `PluginClassLoader` creation and `Thread.currentThread().setContextClassLoader(...)`
- `springSecurityFilterChain` filter registration
- `CXFServlet` registration
- `configureMetrics(servletContext)` call
- `DomibusSessionConfiguration` registration (no session management needed)

---

### Step 5 — Delete unneeded Java source files from `domibus-MSH`

Once the minimal configs compile and wire correctly, delete all packages that are no longer
referenced. Safe to remove entirely:

| Package | Reason |
|---|---|
| `eu.domibus.core.alerts` | Alert engine — not needed |
| `eu.domibus.core.audit` | Audit trail — not needed |
| `eu.domibus.core.earchive` | eArchive — not needed |
| `eu.domibus.core.ebms3` | AS4 protocol engine — not needed |
| `eu.domibus.core.message` | Message processing pipeline — not needed |
| `eu.domibus.core.pmode` | PMode configuration — not needed |
| `eu.domibus.core.scheduler` | Quartz scheduler — not needed |
| `eu.domibus.core.security` | Security/crypto — not needed |
| `eu.domibus.core.user` | User management — not needed |
| `eu.domibus.core.plugin` | Plugin classloader — not needed |
| `eu.domibus.core.metrics` | Dropwizard metrics — not needed |
| `eu.domibus.web.rest` | Keep **only** `TestUDQResource.java`, delete the rest |
| `eu.domibus.web.security` | Security interceptors — not needed |

**Keep:**
- `eu.domibus.core.jms.MinimalJMSManager`
- `eu.domibus.core.spring.MinimalRootConfiguration`
- `eu.domibus.core.spring.DomibusApplicationInitializer` (simplified)
- `eu.domibus.web.spring.MinimalWebConfiguration`
- `eu.domibus.web.rest.TestUDQResource`

---

### Step 6 — Simplify `domibus-MSH` `pom.xml` dependencies

Remove all Maven dependencies that are no longer needed. **Keep only:**

```xml
<!-- Core Domibus -->
<dependency>
    <groupId>eu.domibus</groupId>
    <artifactId>domibus-MSH-api</artifactId>   <!-- JMSManager, JmsMessage -->
</dependency>
<dependency>
    <groupId>eu.domibus</groupId>
    <artifactId>domibus-msh-jms-spi</artifactId>
</dependency>
<dependency>
    <groupId>eu.domibus</groupId>
    <artifactId>domibus-logging</artifactId>
</dependency>

<!-- Spring -->
<dependency>
    <groupId>org.springframework</groupId>
    <artifactId>spring-webmvc</artifactId>
</dependency>
<dependency>
    <groupId>org.springframework</groupId>
    <artifactId>spring-jms</artifactId>
</dependency>

<!-- JMS API (provided by WebLogic) -->
<dependency>
    <groupId>javax.jms</groupId>
    <artifactId>javax.jms-api</artifactId>
    <scope>provided</scope>
</dependency>

<!-- Servlet API (provided by WebLogic) -->
<dependency>
    <groupId>javax.servlet</groupId>
    <artifactId>javax.servlet-api</artifactId>
    <scope>provided</scope>
</dependency>
```

**Remove:** Hibernate, CXF, Quartz, Bouncy Castle, ActiveMQ, Liquibase, Jackson (unless needed for
REST response serialisation), Spring Security, Spring Data, and all other unused dependencies.

---

## Resulting Minimal Dependency Chain

```
domibus-MSH-weblogic (WAR — unchanged)
  ├── domibus-MSH  ← stripped to ~5 files
  │     └── domibus-MSH-api  (JMSManager interface, JmsMessage)
  ├── domibus-msh-jms-weblogic  (ConnectionFactory, JndiDestinationResolver, JmsTemplate)
  │     └── domibus-msh-jms-spi
  │     └── domibus-msh-jms-spi-helper
  └── domibus-msh-taskexecutor-weblogic  (SchedulingTaskExecutor via WorkManager)
```

---

## What Is NOT Changed

- `Weblogic/Domibus-MSH-weblogic/src/main/webapp/WEB-INF/web.xml` — keep (WorkManager refs)
- `Weblogic/Domibus-MSH-weblogic/src/main/webapp/WEB-INF/weblogic.xml` — keep
- `Weblogic/Domibus-MSH-weblogic-common/` — keep as-is
- `Core/Domibus-MSH-distribution/src/main/assembly/weblogic/` — keep all assembly descriptors
- `Core/Domibus-MSH-distribution/src/main/assembly/sampleconfiguration/` — keep as-is
- Maven profiles `-Pweblogic`, `-Psample-configuration`, `-Pdistribution` — keep as-is
- `Weblogic/Domibus-MSH-jms-weblogic/` — keep as-is
- `Weblogic/Domibus-MSH-taskexecutor-weblogic/` — keep as-is
