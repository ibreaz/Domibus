# Domibus 2-AP End-to-End (E2E) Java Testing Framework

This module provides a **REST Assured Java E2E Test Suite** operating over a 2 Access Point (2-AP) topology (`domibus-blue` and `domibus-red`).

It supports both:
1. **Local Docker Compose execution** (ideal for local debugging & manual verification).
2. **Automated Java Testcontainers execution** (ideal for headless CI/CD on Bamboo server).

---

## Folder Structure

```
├── docker/
│   └── 2ap/
│       ├── docker-compose.yml     # 2-AP Docker Compose declaration (Tomcat + H2 + ActiveMQ)
│       └── pmodes/
│           ├── blue-pMode.xml     # AP1 PMode configuration (domibus-blue)
│           └── red-pMode.xml      # AP2 PMode configuration (domibus-red)
└── tests/
    └── domibus-rest-plugin-e2e/   # REST Assured Java E2E Test Module
        ├── pom.xml
        ├── README.md
        └── src/test/java/eu/domibus/rest/plugin/e2e/
            ├── RestPluginCrossApMessageE2EIT.java   # REST Plugin E2E Test
            ├── WsPluginCrossApMessageE2EIT.java     # WS Plugin SOAP E2E Test
            ├── JmsPluginCrossApMessageE2EIT.java    # JMS Plugin E2E Test
            └── cluster/
                ├── Domibus2ApClusterEnvironment.java # Cluster lifecycle manager
                └── DomibusUserBootstrapper.java      # User creation & PMode bootstrapper
```

---

## 1. Managing Local Docker 2-AP Containers

### Start Docker 2-AP Environment:
```bash
docker compose -f docker/2ap/docker-compose.yml up -d --build
```
This boots:
- **AP1 (`domibus-blue`)**: `http://localhost:8080/domibus` (ActiveMQ JMS port: `61616`)
- **AP2 (`domibus-red`)**: `http://localhost:8081/domibus` (ActiveMQ JMS port: `61617`)

### Stop Docker 2-AP Environment:
```bash
docker compose -f docker/2ap/docker-compose.yml down
```

---

## 2. Running E2E Integration Tests

### Run All E2E Tests against Local Docker:
```bash
mvn verify -pl tests/domibus-rest-plugin-e2e -Ddomibus.e2e.target=docker
```

### Run a Specific Test Class:
- **REST Plugin E2E Test**:
  ```bash
  mvn verify -pl tests/domibus-rest-plugin-e2e -Ddomibus.e2e.target=docker -Dit.test=RestPluginCrossApMessageE2EIT
  ```
- **WS Plugin E2E Test**:
  ```bash
  mvn verify -pl tests/domibus-rest-plugin-e2e -Ddomibus.e2e.target=docker -Dit.test=WsPluginCrossApMessageE2EIT
  ```
- **JMS Plugin E2E Test**:
  ```bash
  mvn verify -pl tests/domibus-rest-plugin-e2e -Ddomibus.e2e.target=docker -Dit.test=JmsPluginCrossApMessageE2EIT
  ```

---

## 3. How to Debug E2E Tests

### Method A: Direct IDE Debugging (Recommended)
1. Ensure the local Docker 2-AP containers are started (`docker compose -f docker/2ap/docker-compose.yml up -d`).
2. In **IntelliJ IDEA** or **Eclipse**, open any test class (e.g. `RestPluginCrossApMessageE2EIT.java`).
3. Edit the Run/Debug Configuration:
   - Add VM Options: `-Ddomibus.e2e.target=docker`
4. Set breakpoints inside the test method and click **Debug**.

### Method B: Remote Debugging Maven Test Execution
Run Maven in failsafe debug mode:
```bash
mvn verify -pl tests/domibus-rest-plugin-e2e -Ddomibus.e2e.target=docker -Dmaven.failsafe.debug
```
Maven will pause execution at startup:
`Listening for transport dt_socket at address: 5005`
Attach your IDE using a standard **Remote JVM Debug** run configuration on port `5005`.

### Method C: Remote Debugging Domibus Code inside Docker Container
To step through Domibus Core or REST/WS/JMS Plugin server-side Java code while the test runs:
1. In `docker/2ap/docker-compose.yml`, expose Tomcat JPDA port:
   ```yaml
   environment:
     - JPDA_ADDRESS=*:5005
     - JPDA_TRANSPORT=dt_socket
   ports:
     - "8080:8080"
     - "5005:5005"
   ```
2. Attach your IDE Remote Debugger to `localhost:5005`.
