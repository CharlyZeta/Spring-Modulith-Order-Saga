# Modular Order System - Spring Modulith Showcase 🚀

[![Java 21](https://img.shields.io/badge/Java-21-orange?style=for-the-badge&logo=openjdk)](https://www.oracle.com/java/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.4.1-brightgreen?style=for-the-badge&logo=springboot)](https://spring.io/projects/spring-boot)
[![Spring Modulith](https://img.shields.io/badge/Spring%20Modulith-1.3.1-blue?style=for-the-badge&logo=spring)](https://spring.io/projects/spring-modulith)
[![CI Build](https://img.shields.io/github/actions/workflow/status/CharlyZeta/spring-modulith-order-saga/ci.yml?branch=main&style=for-the-badge&logo=github&label=CI%20Build)](https://github.com/CharlyZeta/spring-modulith-order-saga/actions)
[![Tests Passing](https://img.shields.io/badge/Tests-76%20passed-success?style=for-the-badge&logo=junit5)](https://github.com/CharlyZeta/spring-modulith-order-saga)
[![License](https://img.shields.io/badge/License-MIT-purple?style=for-the-badge)](LICENSE)

Este proyecto es una demostración de nivel profesional sobre cómo construir **Monolitos Modulares** modernos utilizando **Spring Modulith**, **RabbitMQ** y principios de **Domain-Driven Design (DDD)**. 

El objetivo es mostrar una alternativa viable y altamente eficiente a la complejidad operativa de los microservicios, manteniendo la separación de conceptos, la resiliencia transaccional (Saga Pattern), la observabilidad distribuida y la escalabilidad futura.

---

## 🏗️ 1. Arquitectura de Módulos

El sistema está estructurado internamente en **módulos aislados**, validados en tiempo de pruebas por Spring Modulith para evitar el acoplamiento no deseado.

```mermaid
graph TD
    subgraph OrdersModule ["Orders Module"]
        OC["OrderController"] --> OS["OrderService"]
        OS --> OR[("OrderRepository")]
    end

    subgraph InventoryModule ["Inventory Module"]
        IS["InventoryService"] --> IR[("InventoryRepository")]
    end

    subgraph NotificationsModule ["Notifications Module"]
        NS["NotificationService"] --> PORT["NotificationSender (port)"]
        PORT --> RA["Rabbit adapter"]
        PORT --> KA["Kafka adapter"]
    end

    subgraph OrderViewModule ["Order View Module (CQRS read side)"]
        PROJ["OrderViewProjection"] --> MONGO[("MongoDB order_views")]
        OVC["OrderViewController"] --> MONGO
    end

    subgraph SharedEvents ["Shared Domain Events"]
        E1["OrderCreatedEvent"]
        E2["InventoryReservedEvent"]
        E3["OrderCompletedEvent"]
        E4["OrderCancelledEvent"]
    end

    subgraph InfrastructureLayer ["Infrastructure Layer"]
        RMQ["RabbitMQ Broker"]
        KAFKA["Kafka Broker"]
        OUTBOX[("Event Publication Registry")]
    end

    OS -->|Publishes| E1
    E1 -->|Consumed by| IS
    IS -->|Publishes| E2
    E2 -->|Consumed by| OS
    OS -->|Publishes| E3
    OS -->|Publishes| E4
    E3 -->|Consumed by| NS
    E3 -->|Consumed by| IS
    E4 -->|Consumed by| IS
    RA -->|AMQP| RMQ
    KA -->|Kafka| KAFKA
    E1 & E2 & E3 & E4 -->|Projected by| PROJ
    OS -->|Transact via| OUTBOX
    IS -->|Transact via| OUTBOX
    NS -->|Transact via| OUTBOX
```

---

## 🔄 2. Diagrama de Secuencia del Saga Pattern

El sistema implementa una **Saga Coreografiada** mediante eventos de dominio con garantía de **Transactional Outbox**.

![Saga coreografiada con outbox](docs/diagrams/saga-outbox.png)

*Diagrama editable: [`docs/diagrams/saga-outbox.excalidraw`](docs/diagrams/saga-outbox.excalidraw) (abrir en [excalidraw.com](https://excalidraw.com)).*

```mermaid
sequenceDiagram
    autonumber
    actor Client as Cliente / API Client
    participant API as Orders Module
    participant DB as PostgreSQL (Outbox)
    participant INV as Inventory Module
    participant NOTIF as Notifications Module
    participant MQ as RabbitMQ

    rect rgb(235, 245, 255)
        note over Client, INV: Flujo Feliz (Stock Disponible)
        Client->>API: POST /api/orders
        API->>DB: Guarda Pedido (PENDING) + OrderCreatedEvent
        API-->>Client: 200 OK (orderId)
        DB-->>INV: Dispara onOrderCreated
        INV->>INV: Reserva stock atómicamente
        INV->>DB: Publica InventoryReservedEvent (success=true)
        DB-->>API: Dispara onInventoryReserved (success=true)
        API->>DB: Actualiza Pedido a INVENTORY_RESERVED
        Client->>API: POST /api/orders/{id}/confirm
        API->>DB: Actualiza Pedido a COMPLETED + OrderCompletedEvent
        API-->>Client: 204 No Content
        DB-->>INV: Dispara onOrderCompleted
        INV->>INV: Consume la reserva (stock vendido)
        DB-->>NOTIF: Dispara onOrderCompleted
        NOTIF->>MQ: Envía mensaje a notification.email.queue
    end

    rect rgb(255, 235, 235)
        note over Client, INV: Flujo de Falla y Compensación (Stock Insuficiente)
        Client->>API: POST /api/orders (Sin Stock)
        API->>DB: Guarda Pedido (PENDING) + OrderCreatedEvent
        DB-->>INV: Dispara onOrderCreated
        INV->>INV: Falla reserva: Rollback local atómico
        INV->>DB: Publica InventoryReservedEvent (success=false)
        DB-->>API: Dispara onInventoryReserved (success=false)
        API->>DB: Actualiza Pedido a CANCELLED (Saga Rollback)
    end
```

---

## ⚠️ 3. Ejemplo Concreto del Caso de Falla (Saga Rollback & Atomic Reservation)

### 🔴 Escenario: Intento de compra con stock insuficiente
Si un cliente intenta crear un pedido solicitando una cantidad superior al stock disponible de un producto, la reserva atómica en `InventoryService` revierte los cambios locales sin dejar "reservas parciales" colgadas en la base de datos.

#### Ejemplo de Petición HTTP (`POST /api/orders`):
```bash
curl -X POST http://localhost:8081/api/orders \
  -H "Content-Type: application/json" \
  -H "X-Idempotency-Key: idempotency-key-sample-123" \
  -d '{
    "customerId": "CUST-999",
    "customerEmail": "cliente@test.com",
    "items": [
      {
        "productId": "PROD-003",
        "productName": "Keychron MX Mechanical",
        "quantity": 500,
        "unitPrice": 99.99
      }
    ]
  }'
```

#### Resultado en la Saga:
1. El módulo de **Orders** registra el pedido en estado `PENDING`.
2. El módulo de **Inventory** intenta reservar 500 unidades (el seed de `DataInitializer` carga 100) dentro de una transacción propia (`TransactionTemplate` con `REQUIRES_NEW`), separada de la del listener.
3. Al detectar `availableQuantity < 500`, se lanza `InsufficientInventoryException`: se revierte solo la transacción de la reserva (ningún ítem queda reservado a medias) y, en la transacción del listener, se publica `InventoryReservedEvent(success=false)`.
4. El módulo de **Orders** recibe la notificación de fallo y actualiza el pedido a **`CANCELLED`**.
5. Ninguna notificación de compra es enviada al usuario.

---

## 🕵️‍♂️ 4. Observabilidad y Trazabilidad Distribuida

El sistema implementa **Micrometer Tracing**, **Brave** y **Zipkin** con propagación de `traceId` a través de hilos virtuales (`Virtual Threads`) y cabeceras de RabbitMQ (`traceparent`).

### ESTRUCTURA DE TRAZA EN ZIPKIN:
```text
[POST /api/orders] ------------------------------------------------------------- (traza 1)
  ├── [OrdersModule: createOrder & persist PENDING]
  ├── [Spring Modulith: Outbox Event Publication]
  ├── [InventoryModule: onOrderCreated & reserve stock]
  └── [OrdersModule: onInventoryReserved -> INVENTORY_RESERVED]

[POST /api/orders/{id}/confirm] ------------------------------------------------ (traza 2)
  ├── [OrdersModule: confirmOrder -> COMPLETED]
  ├── [InventoryModule: onOrderCompleted -> commit reservation]
  └── [NotificationsModule: onOrderCompleted -> RabbitMQ / Kafka send]
        └── [notification.email.queue / topic notifications.email] -------- (header traceparent)
```

`RabbitMQTracingTest` verifica que el listener del otro lado de RabbitMQ corre con el mismo `traceId` que el emisor. Cada línea de log lleva `[app, traceId, spanId, correlationId]`.

---

## 🔌 5. Broker intercambiable: RabbitMQ o Kafka

Las notificaciones salientes pasan por un **puerto** del módulo `notifications` (`NotificationSender`) con **un adaptador por broker**. El dominio no sabe qué broker hay detrás.

| | RabbitMQ (por defecto) | Kafka (perfil `kafka`) |
|---|---|---|
| Adaptador | `RabbitNotificationSender` | `KafkaNotificationSender` |
| Destino | exchange `notifications.exchange`, routing key `notification.email` | topic `notifications.email` (3 particiones), key = `customerId` |
| Confirmación | sin publisher confirms | espera el ack (`acks=all`, productor idempotente) |

* **Mismo contrato:** ambos envían el mismo JSON (`NotificationMessage`), con fechas ISO-8601 y sin headers de tipo Java. `RabbitNotificationSenderTest` y `KafkaNotificationSenderTest` validan ese contrato contra brokers reales (Testcontainers).
* **Sin notificaciones perdidas por broker caído:** si el envío falla (después de los reintentos de Resilience4j, ver la sección 8, Resiliencia), la excepción se propaga, la publicación queda incompleta en el Event Publication Registry y se reprocesa periódicamente, sin reiniciar la app.
* **Solo se conecta el broker elegido:** cada perfil excluye la auto-configuración del otro.

```bash
docker compose --profile kafka up -d
SPRING_PROFILES_ACTIVE=kafka ./mvnw spring-boot:run
```

---

## 🔎 6. CQRS: read model en MongoDB

El lado de escritura (`orders` + `inventory`, PostgreSQL) y el de lectura están separados. El módulo `orderview` arma una **proyección desnormalizada por pedido** en MongoDB a partir de los cuatro eventos de dominio y la sirve desde su propio endpoint. Las lecturas no tocan PostgreSQL.

```json
GET /api/order-views/{orderId}
{
  "orderId": "04c9...", "customerId": "CUST-E2E", "status": "COMPLETED",
  "totalAmount": 1999.99, "items": [{ "productId": "PROD-001", "quantity": 1, "unitPrice": 1999.99 }],
  "timeline": [
    { "status": "PENDING",            "at": "2026-11-29T00:49:05.831Z" },
    { "status": "INVENTORY_RESERVED", "at": "2026-11-29T00:49:05.905Z" },
    { "status": "COMPLETED",          "at": "2026-11-29T00:49:07.995Z" }
  ]
}
```

* **Tolera duplicados y desorden:** los listeners son async y la entrega es at-least-once, así que cada evento es un upsert idempotente (`$set` + `$addToSet` sobre el timeline) y el estado actual se **deriva** del timeline (los estados terminales ganan), no del último evento que llegó. `OrderViewProjectionTest` lo prueba contra un MongoDB real: reserva proyectada antes que la creación y creación entregada dos veces.
* **Consistencia eventual:** la vista puede ir unos milisegundos detrás del modelo de escritura, y un pedido puede aparecer sin `customerId` hasta que se proyecte su `OrderCreatedEvent`.
* **La lectura caída no frena la escritura:** si MongoDB no está disponible, la app arranca igual y sigue aceptando pedidos (el índice `customerId + createdAt` se crea al iniciar y solo avisa si falla). Las proyecciones fallidas quedan como publicaciones incompletas y se reprocesan periódicamente. `/actuator/health` reporta `DOWN` mientras MongoDB no responda, pero el probe de **readiness** (`/actuator/health/readiness`) solo mira PostgreSQL y el broker, así que la instancia no sale del balanceador.
* Se puede apagar con `app.read-model.enabled=false`.

---

## 🚪 7. API Gateway (Spring Cloud Gateway)

App separada en [`gateway/`](gateway) (Spring Cloud Gateway 2024.0.1, el release train para Spring Boot 3.4.x), puerto **8081**, delante del servicio de pedidos (8080). Es reactiva (WebFlux), por eso no vive dentro del servicio, que es servlet.

* **Routing:** `/api/orders/**`, `/api/inventory/**` y `/api/order-views/**` → servicio de pedidos (`ORDER_SERVICE_URL`). Todo lo demás (por ejemplo `/actuator/**`) da `404` desde afuera.
* **Rate limiting:** `RequestRateLimiter` con Redis (token bucket por IP de cliente, 10 req/s sostenidas y ráfagas de 20). Excedido → `429` con headers `X-RateLimit-*`. Si Redis se cae, el gateway **deja pasar** el tráfico (fail-open) y, con timeouts de 300 ms, sin demorar cada request los 60 s por defecto de Lettuce.
* **Correlation id:** el gateway reutiliza el `X-Correlation-Id` entrante si es válido (`[A-Za-z0-9-]{1,64}`, para evitar log injection) o genera uno; lo reenvía al servicio y lo devuelve en la respuesta, también en los `429`. El servicio lo pone en el MDC, así que cada línea de log del request lo incluye junto al `traceId`.

```bash
curl -i -X POST localhost:8081/api/orders -H 'X-Correlation-Id: demo-001' -H 'Content-Type: application/json' -d '{...}'
# HTTP/1.1 200 OK
# X-Correlation-Id: demo-001
# X-RateLimit-Remaining: 19
```

Tests (`gateway/src/test`, Redis con Testcontainers y un backend stub): ruteo y paths, `404` fuera de las rutas, generación, reuso y saneamiento del correlation id (un único header aunque el servicio también lo devuelva), `429` al superar el límite, y fail-open rápido apagando Redis a mitad del test.

---

## 🛡️ 8. Resiliencia (Resilience4j)

Entre módulos no hay llamadas síncronas (todo va por eventos), así que la resiliencia está donde hay red de por medio:

| Dónde | Qué | Comportamiento |
|---|---|---|
| Gateway → servicio de pedidos | CircuitBreaker + TimeLimiter (Resilience4j) | `502/503/504`, timeouts o circuito abierto → `503` problem+json con `Retry-After: 10`. Con el circuito abierto responde sin llamar al servicio (en la prueba manual: de unos 170 ms a menos de 15 ms). Los `500` de la aplicación pasan tal cual: son bugs, no indisponibilidad. |
| Gateway → servicio de pedidos | Retry | Solo `GET` (reintentar un `POST` podría crear un pedido duplicado), en `502/503/504`, `IOException` o timeout, 2 reintentos con backoff exponencial. |
| Gateway → servicio de pedidos | Timeouts | Conexión 1 s, respuesta 3 s por intento, tope total de 10 s por request. |
| Servicio → broker (RabbitMQ/Kafka) | Retry + CircuitBreaker (`broker`) | 3 intentos con backoff (200 ms, 400 ms). Si el broker sigue caído, el circuito se abre y falla rápido en vez de bloquear los listeners. |
| Listeners fallidos | `IncompletePublicationResubmitter` | Cada 60 s reprocesa las publicaciones incompletas con más de 2 min (notificaciones, proyecciones), así la app se recupera sin reiniciar cuando vuelve el broker o MongoDB. |
| Health | Grupos `liveness` / `readiness` | Readiness = PostgreSQL + broker. MongoDB queda afuera: si se cae el read model, la instancia sigue recibiendo escrituras. |

Tests: `GatewayResilienceTest` (retry de `GET`, `POST` sin retry, `500` sin tocar, timeout → fallback, circuito abierto sin llamar al servicio), `BrokerResilienceTest` (retry, abandono a los 3 intentos, apertura del circuito), `IncompletePublicationResubmitterTest` (una notificación fallida se entrega al reprocesar) y `HealthGroupsTest`.

---

## 📜 9. API Documentation & Swagger UI

La documentación de los endpoints está disponible mediante OpenAPI 3 / Swagger UI cuando la aplicación está en ejecución (directo en el servicio, `:8080`; el gateway no la expone):

* **Swagger UI:** `http://localhost:8080/swagger-ui.html`
* **OpenAPI Specs JSON:** `http://localhost:8080/api-docs`

| Método | Endpoint | Descripción | Cabeceras Opcionales |
|---|---|---|---|
| `POST` | `/api/orders` | Crear un nuevo pedido | `X-Idempotency-Key` |
| `GET` | `/api/orders/{orderId}` | Consultar pedido por ID | - |
| `GET` | `/api/orders` | Listar todos los pedidos (Paginado) | - |
| `POST` | `/api/orders/{orderId}/confirm` | Confirmar un pedido reservado (`INVENTORY_RESERVED` → `COMPLETED`) y consumir su stock. `204` si se confirmó o ya estaba confirmado, `404` si no existe, `409` si no tiene reserva activa (`PENDING`/`CANCELLED`) o hubo una modificación concurrente | - |
| `POST` | `/api/orders/{orderId}/cancel` | Cancelar un pedido reservado y liberar su stock. `204` si se canceló o ya estaba cancelado (idempotente), `404` si no existe, `409` si la reserva sigue en curso (`PENDING`), ya fue confirmado (`COMPLETED`) o hubo una modificación concurrente | - |
| `GET` | `/api/orders/customer/{customerId}` | Listar pedidos por cliente | - |
| `GET` | `/api/order-views/{orderId}` | Vista CQRS del pedido (MongoDB) con estado y timeline. `404` si todavía no se proyectó | - |
| `GET` | `/api/order-views?customerId=...` | Vistas de un cliente, paginadas, más recientes primero | - |
| `GET` | `/api/inventory/{productId}` | Stock disponible y reservado de un producto | - |
| `POST` | `/api/inventory` | Cargar stock de un producto (sin auth ni validación: ver brechas conocidas) | - |
| `GET` | `/actuator/health/readiness` · `/liveness` | Probes para el orquestador (solo directo en `:8080`) | - |

---

## ⚖️ 10. Decisiones y trade-offs

Cada decisión con lo que se descartó y lo que cuesta. Las brechas conocidas están al final: no se esconden.

| # | Decisión | Alternativa descartada | Costo que se acepta |
|---|---|---|---|
| 1 | **Monolito modular** (Spring Modulith) con límites verificados en test (`ModulithArchitectureTest`) | Microservicios desde el día 1 | Un solo deployable: los módulos escalan y se despliegan juntos. A cambio, sin red ni consistencia distribuida entre módulos; extraer uno más adelante es mover un paquete que ya se comunica solo por eventos. |
| 2 | **Saga coreografiada** por eventos de dominio | Saga orquestada (un coordinador con máquina de estados) | El flujo completo no está en un solo lugar: se reparte entre listeners (por eso los diagramas). Agregar pasos sin un orquestador obliga a pensar cada evento nuevo. |
| 3 | **Outbox con el Event Publication Registry** (la publicación se guarda en la misma transacción que el cambio) | Publicar al broker dentro de la transacción, o CDC con Debezium | Entrega **at-least-once**: cada listener tiene que tolerar duplicados. Inventario registra lo que hizo por orden (`inventory_reservations`), órdenes solo avanza desde `PENDING` y la proyección hace upserts; `InventoryIdempotencyTest` reentrega cada evento. Con el `completion-mode` por defecto, la tabla `event_publication` conserva las filas completadas y crece. |
| 4 | **Confirmación explícita** (`INVENTORY_RESERVED` → `POST /confirm` → `COMPLETED`) | Completar la orden apenas se reserva | Una llamada más para el cliente. A cambio, cada reserva termina vendida **o** liberada, nunca las dos (con `@Version` en `Order`). |
| 5 | **Bloqueo optimista** (`@Version`) en `Order` e `InventoryItem` | Bloqueo pesimista (`SELECT ... FOR UPDATE`) | Bajo contención real, una de dos operaciones concurrentes pierde: `409` en la API o reserva fallida en la saga. No hay espera ni deadlocks. |
| 6 | **Broker detrás de un puerto** propio (`NotificationSender`), RabbitMQ por defecto y Kafka por perfil, con un contrato de integración propio (`NotificationMessage`) | Event externalization de Spring Modulith (publicar los eventos de dominio tal cual) | Más código (un adaptador por broker), pero el contrato externo no acopla a los consumidores a los eventos internos y cambiar de broker es un perfil. Rabbit sin publisher confirms: un mensaje que el broker pierde después de aceptarlo no se detecta. |
| 7 | **Kafka con ack síncrono** (`acks=all`, espera hasta 10 s) | Fire-and-forget | Latencia por notificación y el hilo del listener bloqueado mientras espera (virtual thread, barato). A cambio, una falla del broker llega al registry y no se pierde en silencio. |
| 8 | **Read model en MongoDB alimentado in-process** por listeners del módulo `orderview` | Consumir los eventos desde Kafka en un servicio aparte | El lado de lectura no escala por separado del de escritura. A cambio funciona igual con cualquier broker y hereda el outbox. Consistencia eventual; el estado se deriva del timeline para tolerar desorden y duplicados. |
| 9 | **Gateway como app separada** (Spring Cloud Gateway, reactivo) | Gateway MVC embebido, o Nginx/Traefik | Un deployable más y Redis para el rate limit. Rate limit por IP: detrás de un load balancer todos comparten cupo (marcado `shortcut:` en el código). |
| 10 | **Rate limit fail-open** (si Redis cae, se deja pasar) con timeouts de 300 ms | Fail-closed (rechazar todo si Redis cae) | Durante una caída de Redis no hay límite. Se prefiere disponibilidad del punto de entrada. |
| 11 | **Retry solo para `GET`** en el gateway; los `POST` fallan rápido | Reintentar todo | El cliente ve el `503` de un `POST` y decide. Reintentar es seguro de su lado con `X-Idempotency-Key`. |
| 12 | **Reprocesamiento periódico** de publicaciones incompletas (cada 60 s, con más de 2 min) | Reintentar solo al reiniciar | Un listener que tarde más de 2 min podría correr dos veces. Las notificaciones no se deduplican: el consumidor externo puede recibir alguna repetida. |
| 13 | **Readiness sin MongoDB** | Health único | `/actuator/health` puede dar `DOWN` mientras la instancia sigue sirviendo escrituras: hay que mirar los probes, no el health agregado. |
| 14 | **H2 (modo PostgreSQL) para la suite principal**, Testcontainers para cada adaptador | PostgreSQL con Testcontainers en todos los tests | La suite corre rápido y sin Docker para la lógica, pero H2 no es PostgreSQL: la carrera de idempotencia y el bloqueo optimista se prueban contra H2. |

### Brechas conocidas
* **Órdenes en vuelo al migrar a V3:** la idempotencia de inventario se apoya en `inventory_reservations` (una fila por orden). Las órdenes reservadas antes de esa migración no tienen fila, así que su confirmación o cancelación no movería el stock.
* **Las reservas no vencen:** una orden que nunca se confirma ni se cancela retiene su stock indefinidamente.
* **`POST /api/inventory` no tiene autenticación ni validación** y el gateway lo expone: cualquiera puede cargar stock. No hay auth en el sistema todavía.
* **Kafka sin indicador de salud:** con el perfil `kafka`, el readiness no ve al broker.

---

## 🛠️ Stack Tecnológico

* **Java 21** (con Virtual Threads habilitados).
* **Spring Boot 3.4.1**.
* **Spring Modulith 1.3.1** (Verificación arquitectónica y Event Publication Registry).
* **RabbitMQ 3.13** (broker por defecto para notificaciones salientes, con Dead Letter Queue).
* **Apache Kafka 3.8** (broker alternativo, se activa con el perfil `kafka`).
* **Spring Cloud Gateway 2024.0.1** + **Redis 7** (entrada única, rate limiting, correlation id).
* **Resilience4j 2.2** (circuit breaker, retry y time limiter en el gateway y en los envíos al broker).
* **PostgreSQL 15** & **Flyway** (modelo de escritura y migraciones de esquema).
* **MongoDB 7** (read model CQRS: `order_views`).
* **H2 Database** (Modo PostgreSQL para ejecución autónoma de tests en memoria).
* **Micrometer & Zipkin** (Trazabilidad distribuida).
* **JUnit 5, AssertJ, Awaitility, Mockito, JaCoCo** (Suite completa de pruebas).
* **Testcontainers** (RabbitMQ, Kafka, MongoDB y Redis reales: contratos de los adaptadores, read model, DLQ, propagación de trazas y gateway). Ningún test depende de infraestructura levantada a mano.

---

## 🚀 Cómo Ejecutarlo Localmente

### 1. Levantar Infraestructura con Docker:
```bash
docker compose up -d                    # PostgreSQL, RabbitMQ, MongoDB, Redis, Zipkin
docker compose --profile kafka up -d    # + Kafka
```

### 2. Compilar y Ejecutar la Aplicación:
```bash
./mvnw spring-boot:run                          # servicio de pedidos en :8080
./mvnw -f gateway/pom.xml spring-boot:run       # API Gateway en :8081 (entrada pública)
```
Los valores por defecto apuntan al `docker-compose`. Fuera de desarrollo local se pisan por variables de entorno: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `RABBITMQ_HOST`, `RABBITMQ_PORT`, `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD`, `MONGODB_URI` y `ZIPKIN_ENDPOINT`. El log queda en `INFO`; para más detalle: `LOGGING_LEVEL_COM_SHOWCASE_ORDERSYSTEM=DEBUG`.

### 3. Ejecutar la Suite Completa de Tests:
```bash
./mvnw test
./mvnw -f gateway/pom.xml test
```
Los tests de RabbitMQ, Kafka, MongoDB y Redis usan Testcontainers y necesitan Docker.

### 4. Dashboards y Monitoreo:
* **Swagger UI:** [http://localhost:8080/swagger-ui.html](http://localhost:8080/swagger-ui.html)
* **Zipkin (Trazas):** [http://localhost:9411](http://localhost:9411)
* **Prometheus Metrics:** [http://localhost:8080/actuator/prometheus](http://localhost:8080/actuator/prometheus)
* **RabbitMQ Manager:** [http://localhost:15672](http://localhost:15672) (user: `guest`, pass: `guest`)

---
Desarrollado como un showcase de arquitectura moderna en el ecosistema Spring. 🌍
