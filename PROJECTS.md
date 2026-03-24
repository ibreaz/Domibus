# Domibus 5.1.9 – Project Modules Overview

This document describes every Maven module in the **Domibus 5.1.9-HF1** multi-module project and identifies which modules are not consumed as a dependency by any other module in the project.

---

## Module Structure

The project is organised in two top-level aggregators:

| Aggregator | Path |
|---|---|
| `core` | `Core/` |
| `weblogic` | `Weblogic/` |

---

## Core Modules

### 1. `domibus-logging` — Domibus MSH Logging
**Path:** `Core/Domibus-MSH-logging`

Foundational logging library shared by all other modules. Provides Domibus-specific logging utilities, MDC (Mapped Diagnostic Context) helpers, and log configuration support. It has **no internal dependencies** on other Domibus modules, making it the base of the dependency tree.

**Depends on (eu.domibus):** —

---

### 2. `domibus-ext-model` — Domibus MSH External Model
**Path:** `Core/Domibus-ext-model`

Defines the external-facing data model: DTOs (Data Transfer Objects) and value objects that are shared across the public API, plugins, and SPIs. Acts as a pure model library with no business logic and **no internal Domibus dependencies**, so it can safely be consumed by any layer.

**Depends on (eu.domibus):** —

---

### 3. `domibus-api` — Domibus MSH API
**Path:** `Core/Domibus-MSH-api`

Contains the public Java service interfaces and domain model that internal components and extension points use to interact with the MSH core. Consumers code against these interfaces rather than the implementation. Depends only on the logging library.

**Depends on (eu.domibus):** `domibus-logging`

---

### 4. `domibus-MSH-spi` — Domibus MSH SPI
**Path:** `Core/Domibus-MSH-spi`

Defines the **Service Provider Interfaces** (SPIs) for the MSH core — the extension contracts that third-party or platform-specific implementations must fulfil (e.g. certificate management, crypto, pull-request handling). Depends on the external model for shared types.

**Depends on (eu.domibus):** `domibus-ext-model`

---

### 5. `domibus-iam-spi` — Domibus IAM SPI
**Path:** `Core/Domibus-iam-spi`

Defines the **Identity and Access Management SPI** — the contracts for pluggable authentication and authorisation providers. Implementations of this SPI allow Domibus to integrate with external IAM/SSO solutions without changing the core.

**Depends on (eu.domibus):** `domibus-ext-model`

---

### 6. `domibus-plugin-api` — Domibus MSH Plugin API
**Path:** `Core/Domibus-plugin-api`

Provides the **Plugin API** used to build Domibus message-exchange plugins (e.g. WS Plugin, JMS Plugin, FS Plugin). Contains the contracts, annotations, and base classes a plugin developer must implement to integrate with the Domibus gateway.

**Depends on (eu.domibus):** `domibus-logging`, `domibus-ext-model`

---

### 7. `domibus-msh-jms-spi` — Domibus MSH JMS SPI
**Path:** `Core/Domibus-MSH-jms-spi`

Defines the **JMS abstraction SPI** — the interfaces the core uses to interact with a JMS broker without being tied to a specific provider (WebLogic JMS, ActiveMQ, etc.). Platform-specific modules implement these interfaces. Has **no internal Domibus dependencies**.

**Depends on (eu.domibus):** —

---

### 8. `domibus-msh-jms-spi-helper` — Domibus MSH JMS SPI Helper
**Path:** `Core/Domibus-MSH-jms-spi-helper`

Provides **shared helper utilities** for modules that implement the JMS SPI (e.g. message conversion, queue mapping helpers). Reduces code duplication across the various platform-specific JMS implementations.

**Depends on (eu.domibus):** `domibus-msh-jms-spi`, `domibus-logging`

---

### 9. `domibus-msh-db` — Domibus MSH Database
**Path:** `Core/Domibus-MSH-db`

Contains all **database migration scripts** managed by Liquibase. Handles schema creation and incremental upgrades for Oracle and MySQL/MariaDB. Produces a JAR of SQL scripts that the MSH core applies at startup. Has **no internal Domibus dependencies**.

**Depends on (eu.domibus):** —

---

### 10. `domibus-msh-ext-services-delegate` — Domibus MSH Ext Services Delegate
**Path:** `Core/Domibus-MSH-ext-services-delegate`

Provides **delegate (adapter) implementations** that bridge the internal API (`domibus-api`) to the external-facing Plugin API and IAM SPI. Used by application-server-specific modules to wire up external service calls without duplicating adapter logic.

**Depends on (eu.domibus):** `domibus-api`, `domibus-logging`, `domibus-ext-model`, `domibus-plugin-api`, `domibus-iam-spi`, `domibus-MSH-spi`

---

### 11. `domibus-MSH` — Domibus MSH Core
**Path:** `Core/Domibus-MSH`

The **heart of the Domibus gateway** — implements the AS4 message exchange protocol, message processing pipeline, PMode configuration, security, monitoring, administration REST/SOAP endpoints, and all core business logic. All other modules either feed into or are assembled around this module.

**Depends on (eu.domibus):** `domibus-plugin-api`, `domibus-iam-spi`, `domibus-MSH-spi`, `domibus-api`, `domibus-msh-jms-spi`, `domibus-logging`, `domibus-ext-model`, `domibus-msh-db`

---

### 12. `domibus-msh-distribution` — Domibus MSH Distribution
**Path:** `Core/Domibus-MSH-distribution`

Packaging and **distribution assembly** module. Produces the final distributable artefacts (ZIP archives, WAR files, configuration bundles) for generic deployments. Uses the Maven Assembly Plugin and Cargo Plugin to bundle the application. Has **no internal Domibus dependencies** — it consumes built artefacts via the assembly descriptor.

**Depends on (eu.domibus):** —

---

## Weblogic Modules

### 13. `domibus-msh-jms-weblogic` — Domibus MSH JMS WebLogic
**Path:** `Weblogic/Domibus-MSH-jms-weblogic`

The **WebLogic-specific implementation of the JMS SPI**. Integrates Domibus with Oracle WebLogic JMS (queues, topics, connection factories) and implements the interfaces defined in `domibus-msh-jms-spi`.

**Depends on (eu.domibus):** `domibus-msh-jms-spi`, `domibus-msh-jms-spi-helper`, `domibus-api`, `domibus-plugin-api`, `domibus-logging`

---

### 14. `domibus-msh-taskexecutor-weblogic` — Domibus MSH TaskExecutor for WebLogic
**Path:** `Weblogic/Domibus-MSH-taskexecutor-weblogic`

Provides a **WebLogic-specific task executor** implementation backed by WebLogic Work Managers and Managed Executor Services. Allows Domibus to schedule and execute asynchronous tasks using native WebLogic threading facilities.

**Depends on (eu.domibus):** `domibus-plugin-api`, `domibus-logging`

---

### 15. `domibus-MSH-weblogic-common` — Domibus MSH WebLogic Common
**Path:** `Weblogic/Domibus-MSH-weblogic-common`

Contains **common WebLogic integration components** shared between the WebLogic deployment and any WebLogic-specific extensions: Spring configuration, JNDI wiring, security integration, and WebLogic-specific servlet filters. Bridges the core MSH with the WebLogic container.

**Depends on (eu.domibus):** `domibus-MSH`, `domibus-msh-ext-services-delegate`, `domibus-logging`, `domibus-api`

---

### 16. `domibus-MSH-weblogic` — Domibus MSH WebLogic
**Path:** `Weblogic/Domibus-MSH-weblogic`

The **top-level WebLogic deployment module**. Assembles and packages the complete Domibus application as a WAR/EAR ready for deployment on Oracle WebLogic Server. Aggregates the core MSH, WebLogic-specific JMS, task executor, and common integration modules into one deployable unit.

**Depends on (eu.domibus):** `domibus-MSH`, `domibus-msh-jms-weblogic`, `domibus-msh-taskexecutor-weblogic`, `domibus-ext-model`, `domibus-MSH-weblogic-common`, `domibus-logging`

---

## Dependency Graph (Internal)

```
domibus-logging  ◄─────────────────────────────────────────────────────┐
domibus-ext-model  ◄──────────────────────────────────────────────┐    │
domibus-api  (→ logging)  ◄───────────────────────────────────┐   │    │
domibus-MSH-spi  (→ ext-model)  ◄─────────────────────────┐   │   │    │
domibus-iam-spi  (→ ext-model)  ◄──────────────────────┐   │   │   │    │
domibus-plugin-api  (→ logging, ext-model)  ◄───────┐   │   │   │   │    │
domibus-msh-jms-spi  ◄──────────────────────────┐   │   │   │   │   │    │
domibus-msh-jms-spi-helper (→ jms-spi,logging)  │   │   │   │   │   │    │
domibus-msh-db  ◄──────────────────────────────┐│   │   │   │   │   │    │
                                                ││   │   │   │   │   │    │
domibus-MSH  ──────────────────────────────────┘┘───┘───┘───┘───┘   │    │
                                                                      │    │
domibus-msh-ext-services-delegate ────────────────────────────────────┘    │
                                                                            │
domibus-msh-jms-weblogic  (→ jms-spi, jms-spi-helper, api, plugin-api)    │
domibus-msh-taskexecutor-weblogic  (→ plugin-api, logging)                 │
domibus-MSH-weblogic-common  (→ MSH, ext-services-delegate, api, logging)  │
                                                                            │
domibus-MSH-weblogic  (→ MSH, jms-weblogic, taskexecutor-weblogic,         │
                          ext-model, weblogic-common, logging) ─────────────┘
domibus-msh-distribution  (no internal deps — packaging only)
```

---

## Modules Not Used by Any Other Module

The following modules are **not declared as a dependency** by any other module within this project. They are **end-point artefacts** (deployable applications or distribution packages) rather than reusable libraries:

| Module | ArtifactId | Reason |
|---|---|---|
| **Domibus MSH WebLogic** | `domibus-MSH-weblogic` | Top-level deployable WAR/EAR for WebLogic — the final assembled application. |
| **Domibus MSH Distribution** | `domibus-msh-distribution` | Distribution packaging module — produces ZIP/WAR bundles for delivery, not consumed as a library. |

> **Note:** All other 14 modules are consumed as dependencies by at least one sibling module.
