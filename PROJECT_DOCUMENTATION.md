# FleetPulse Project Technical Documentation

> Scope: this document describes the files currently present in this repository. Database details are inferred from checked-in migrations and entity mappings; no live production database or deployed environment was inspected. Broader goals in design documents are identified separately from implemented code.

## Contents

1. [Project Overview](#1-project-overview)
2. [Technology Stack](#2-technology-stack)
3. [Complete Project Structure](#3-complete-project-structure)
4. [System Architecture](#4-system-architecture)
5. [Functional Modules](#5-functional-modules)
6. [API Documentation](#6-api-documentation)
7. [Controller Inventory](#7-controller-inventory)
8. [Service Layer Documentation](#8-service-layer-documentation)
9. [Repository Layer Documentation](#9-repository-layer-documentation)
10. [Entity, DTO and Model Documentation](#10-entity-dto-and-model-documentation)
11. [Database Documentation](#11-database-documentation)
12. [Authentication and Authorization](#12-authentication-and-authorization)
13. [Business Workflows](#13-business-workflows)
14. [Exception Handling and Validation](#14-exception-handling-and-validation)
15. [External Integrations](#15-external-integrations)
16. [Configuration and Environment Variables](#16-configuration-and-environment-variables)
17. [Frontend Documentation](#17-frontend-documentation)
18. [Build, Installation and Execution](#18-build-installation-and-execution)
19. [Testing Documentation](#19-testing-documentation)
20. [Current Implementation Status](#20-current-implementation-status)
21. [Project Statistics and Inventory](#21-project-statistics-and-inventory)

## 1. Project Overview

FleetPulse is a multi-tenant logistics operations platform. The implemented backend provides tenant-scoped customer/address management, order and shipment operations, warehouse inventory and reservations, simulated payments, delivery assignment, and GPS tracking.

The business problem described in the BRD/SRS is fragmented logistics operations: logistics companies need to manage customers, fulfilment, stock, delivery partners, and shipment visibility in a shared platform while keeping company data isolated by tenant.

Implemented objectives include:

- Deriving tenant identity from a verified JWT claim and applying tenant-scoped service/repository operations.
- Creating orders with decimal totals, an address snapshot and an idempotency key.
- Persisting and publishing events using a database outbox and Kafka.
- Preventing inventory over-reservation through conditional updates and schema constraints.
- Simulating payment outcomes without real payment processing.
- Assigning drivers and enforcing assignment state transitions.
- Persisting GPS history, caching latest location in Redis, and broadcasting over STOMP/WebSocket.

The domain roles are TENANT_ADMIN, CUSTOMER, DELIVERY_PARTNER, WAREHOUSE_MANAGER, and SUPPORT_AGENT. Platform administration uses the platform:admin OAuth scope. These role names exist in the membership model; user accounts, role-to-scope provisioning, login UI, and account lifecycle APIs do not exist in this codebase.

## 2. Technology Stack

| Technology | Version | Purpose | Where used |
|---|---|---|---|
| Java | 21 | Language/runtime baseline | Backend source and POM |
| Spring Boot | 4.2.0 | Application bootstrap and dependency management | backend/pom.xml |
| Spring MVC / Web MVC | Boot-managed | REST controllers and servlet filter | backend Java source |
| Spring Data JPA / Hibernate | Boot-managed | ORM, repositories and transactions | Domain and infrastructure packages |
| Spring Security | Boot-managed | Stateless authorization | platform/security |
| OAuth2 Resource Server / JOSE | Boot-managed | JWT bearer token validation | SecurityConfiguration |
| Spring Kafka | Boot-managed | Event producer and listeners | OrderEventPublisher and Kafka consumers |
| Spring Data Redis | Boot-managed | Latest GPS cache | TrackingService |
| Spring Messaging/WebSocket | Boot-managed | STOMP endpoint and simple broker | tracking/config and tracking/security |
| Jackson 3 | Boot-managed | JSON serialization | tools.jackson imports and Boot web JSON |
| Jakarta Bean Validation | Boot-managed | DTO validation | API request records |
| PostgreSQL | 17 local Compose image | Relational database | Compose and Flyway SQL |
| Flyway | Boot-managed | Database migrations | backend/src/main/resources/db/migration |
| Apache Kafka | 3.9.1 local Compose image | Asynchronous event transport | Compose and Kafka listeners |
| Redis | 7 local Compose image | GPS latest-value cache | Compose and TrackingService |
| Maven | Not pinned | Build/dependency tool | backend/pom.xml |
| Maven Wrapper | Scripts present, wrapper config absent | Intended Maven bootstrap | backend/mvnw and mvnw.cmd; .mvn/wrapper files not found |
| JUnit Jupiter / Spring Boot test | Boot-managed | Context test support | backend/src/test |
| Lombok | Boot-managed optional dependency | Annotation processor dependency | Declared in POM; no Lombok annotations found |
| React/frontend tooling | Not found | No frontend implementation | frontend tree is empty |

Only Java, Spring Boot and local service image versions are explicit. Other library versions are inherited from Spring Boot dependency management.

## 3. Complete Project Structure

~~~text
FleetPulse/
├── README.md, HELP.md, LICENSE
├── docker-compose.yml
├── docs/
│   ├── 01-requirements/       BRD/SRS
│   ├── 02-system-design/      HLD, architecture, infrastructure/service designs
│   ├── 03-low-level-design/   API, class, database, event, sequence designs
│   ├── 04-development/        standards, roadmap, workflow, task allocation
│   ├── 05-testing/            test strategy
│   └── 06-deployment/         deployment, CI/CD, monitoring strategy
├── backend/
│   ├── pom.xml, mvnw, mvnw.cmd
│   ├── src/main/java/com/FleetPulse/
│   │   ├── FleetpulseApplication.java
│   │   ├── customer/{api,application,domain,infrastructure}/
│   │   ├── delivery/{api,application,domain,infrastructure}/
│   │   ├── inventory/{api,application,domain,infrastructure}/
│   │   ├── order/{api,application,domain,infrastructure}/
│   │   ├── payment/{api,application,domain,infrastructure}/
│   │   ├── platform/{api,security,tenant}/
│   │   ├── tenant/{api,application,domain,infrastructure}/
│   │   └── tracking/{api,application,config,domain,infrastructure,security}/
│   ├── src/main/resources/application.yaml
│   ├── src/main/resources/db/migration/  12 SQL files
│   └── src/test/java/com/FleetPulse/FleetpulseApplicationTests.java
├── frontend/fleetpulse-ui/    Empty scaffold
├── backend/api-gateway/       Empty scaffold
├── backend/services/identity-service/ Empty scaffold
├── infra-structure/{docker,monitoring}/ Empty scaffolds
└── scripts/                   Empty scaffold
~~~

There are 123 production Java files and one test Java file. No root Maven POM exists; the Maven project is backend/pom.xml. The wrapper scripts have no .mvn/wrapper properties/JAR in the repository. IntelliJ should import backend/pom.xml.

Package responsibilities: api contains controllers and API records; application contains business services, Kafka components and exceptions; domain contains entities/state rules/enums; infrastructure contains Spring Data repositories. platform contains shared error handling, JWT/tenant helpers and correlation ID handling. Tracking also has WebSocket configuration and subscription authorization.

### Application entry point

com.FleetPulse.FleetpulseApplication.main starts Spring Boot and enables scheduling. Component scanning covers com.FleetPulse. Startup configures web/security/JPA/Kafka/Redis/WebSocket, applies Flyway migrations and validates Hibernate mappings. OrderEventPublisher runs periodically. HTTP uses Spring Boot's default port 8080; no explicit server port is configured.

## 4. System Architecture

The current runtime is a layered modular monolith, despite the microservice target described in design documents:

1. Spring Security validates JWT and checks request authorities.
2. CorrelationIdFilter accepts a safe X-Correlation-ID or creates a UUID.
3. A controller validates input and invokes an application service.
4. Services enforce business and tenant rules inside transactions and use repositories.
5. Persistence uses one PostgreSQL datasource and shared Flyway schema.
6. Services save outbox rows transactionally; a scheduled publisher sends them to Kafka.
7. Kafka listeners process order and payment/inventory outcome events.
8. Tracking additionally writes Redis, broadcasts with STOMP, and persists history.

~~~mermaid
flowchart LR
  Client[REST or driver client] --> Security[JWT security]
  Security --> Correlation[Correlation ID filter]
  Correlation --> Controllers[11 REST controllers]
  Controllers --> Services[Application services]
  Services --> Repositories[Spring Data repositories]
  Repositories --> DB[(PostgreSQL)]
  Services --> Outbox[(Transactional outbox)]
  Outbox --> Publisher[Scheduled publisher]
  Publisher --> Kafka[(Kafka)]
  Kafka --> Consumers[Inventory and order consumers]
  Services --> Redis[(Latest GPS cache)]
  Services --> STOMP[STOMP simple broker]
  STOMP --> Clients[Authorized WebSocket subscribers]
~~~

Patterns used include package-by-capability, layered services, Spring Data repository, transactional aggregate updates, order/shipment history, outbox publishing, idempotency hashes/keys, tenant-scoped queries, optimistic version fields and conditional inventory updates.

The design docs propose independently owned microservices, gateway, and service-specific persistence. Those deployables/databases are not present: this source shares one process, datasource, and outbox.

Frontend-backend communication cannot be traced because no frontend source exists. Backend interfaces are JSON REST under /api/v1 and STOMP at /ws.

## 5. Functional Modules

| Module | Business purpose/features | Main classes/APIs | Entities and dependencies |
|---|---|---|---|
| Tenant/platform | Tenant create/read/status, membership creation, tenant context/guard, error and security baseline | TenantController, TenantService, TenantAccessGuard, TenantContext, SecurityConfiguration; /api/v1/tenants | Tenant, TenantMembership; shared by business modules |
| Customer | Customer create/list/get/patch and address create/list/patch/delete with tenant checks | CustomerController, CustomerAddressController, CustomerService, CustomerAddressService | Customer, CustomerAddress; order creation verifies customer/address |
| Order/shipment | Idempotent order create/read, totals, address snapshot, cancel, histories, outbox | OrderController, ShipmentController, OrderService, OrderEventPublisher, PaymentOutcomeConsumer | CustomerOrder, OrderItem, Shipment, histories, OutboxEvent; exchanges events with inventory/payment |
| Inventory | Warehouse, stock adjustments, reservations/release, movement ledger, order-created consumer | WarehouseController, InventoryReservationController, InventoryService, OrderCreatedInventoryConsumer | Warehouse, InventoryItem, InventoryReservation, StockMovement; order event flow |
| Payment | Simulated payment outcomes, amount/currency validation, idempotency, event publication | PaymentController, PaymentService | PaymentTransaction, shared OutboxEvent; order consumer receives result |
| Delivery | Driver availability, assignment, state changes, S3 reference persistence | DriverController, DeliveryAssignmentController, DeliveryService | Driver, DeliveryAssignment, Shipment, OutboxEvent; tracking checks assignments |
| Tracking | GPS validation, active sessions/history, Redis cache, Kafka event, STOMP broadcast | TrackingController, TrackingService, TrackingWebSocketConfiguration, TenantWebSocketInterceptor | TrackingSession, LocationUpdate; DeliveryAssignment, Redis, Kafka and WebSocket |

## 6. API Documentation

### General API behavior

- Application routes use /api/v1 and JSON bodies.
- UUID identifiers; Java Instant fields serialize as ISO-8601 timestamps.
- X-Correlation-ID accepts [A-Za-z0-9._:-]{1,100}; invalid/missing values are replaced with a UUID and echoed in the response.
- Idempotency-Key is required for order create, payment, reservation and assignment. Controllers check blank/maximum length for order, payment, reservation and assignment.
- Every application endpoint requires an authenticated bearer JWT. Actuator health is public.
- No OpenAPI document/schema is present. Response shapes below come from controller return types and response records.

### Tenant APIs

| Method/path | Purpose and authorization | Request | Response |
|---|---|---|---|
| POST /api/v1/tenants | Create; SCOPE_platform:admin | CreateTenantRequest{name} | 201 TenantResponse + Location |
| GET /api/v1/tenants/{tenantId} | Read; authenticated; service allows own tenant or platform admin | UUID path | 200 TenantResponse |
| PATCH /api/v1/tenants/{tenantId}/status | Change status; SCOPE_platform:admin | UpdateTenantStatusRequest{status} | 200 TenantResponse |
| POST /api/v1/tenants/{tenantId}/members | Add membership; SCOPE_tenants:members:write; service also checks tenant/admin | AddTenantMemberRequest{userId,role} | 201 MemberResponse + Location |

### Customer and address APIs

| Method/path | Purpose and authorization | Request/query | Response |
|---|---|---|---|
| POST /api/v1/customers | Create; SCOPE_customers:write | CreateCustomerRequest | 201 CustomerResponse + Location |
| GET /api/v1/customers | Tenant page; SCOPE_customers:read | page=0,size=20 defaults; page >=0 and size 1..100 | 200 Page<CustomerResponse> |
| GET /api/v1/customers/{customerId} | Read tenant customer; SCOPE_customers:read | UUID path | 200 CustomerResponse |
| PATCH /api/v1/customers/{customerId} | Update name/email/phone; SCOPE_customers:write | UpdateCustomerRequest | 200 CustomerResponse |
| POST /api/v1/customers/{customerId}/addresses | Create; SCOPE_customers:write | CreateAddressRequest | 201 CustomerAddressResponse + Location |
| GET /api/v1/customers/{customerId}/addresses | List; SCOPE_customers:read | UUID path | 200 array of CustomerAddressResponse |
| PATCH /api/v1/customers/{customerId}/addresses/{addressId} | Update; SCOPE_customers:write | UpdateAddressRequest | 200 CustomerAddressResponse |
| DELETE /api/v1/customers/{customerId}/addresses/{addressId} | Delete; SCOPE_customers:write | UUID paths | 204 empty |

### Order/shipment APIs

| Method/path | Purpose and authorization | Request | Response |
|---|---|---|---|
| POST /api/v1/orders | Create order/shipment/outbox; SCOPE_orders:write; Idempotency-Key required | CreateOrderRequest | 201 OrderResponse + Location |
| GET /api/v1/orders/{orderId} | Read tenant order; SCOPE_orders:read | UUID path | 200 OrderResponse |
| POST /api/v1/shipments/{shipmentId}/cancel | Cancel order and shipment; SCOPE_orders:write | CancelShipmentRequest{reason} | 202 empty |

### Inventory APIs

| Method/path | Purpose and authorization | Request | Response |
|---|---|---|---|
| POST /api/v1/warehouses | Create; SCOPE_inventory:write | CreateWarehouseRequest | 201 WarehouseResponse + Location |
| GET /api/v1/warehouses/{warehouseId}/inventory | Read; SCOPE_inventory:read | UUID path | 200 array of InventoryItemResponse |
| POST /api/v1/warehouses/{warehouseId}/stock-adjustments | Receive or issue; SCOPE_inventory:write | StockAdjustmentRequest | 200 InventoryItemResponse |
| POST /api/v1/inventory/reservations | Reserve; SCOPE_inventory:write; Idempotency-Key required | ReserveInventoryRequest | 200 array of ReservationResponse |
| DELETE /api/v1/inventory/reservations/{reservationId} | Release; SCOPE_inventory:write | UUID path | 204 empty |

### Payment APIs

| Method/path | Purpose and authorization | Request | Response |
|---|---|---|---|
| POST /api/v1/payments | Simulate; SCOPE_payments:write; Idempotency-Key required | SimulatePaymentRequest | 201 PaymentResponse + Location |
| GET /api/v1/payments/{paymentId} | Read; SCOPE_payments:read | UUID path | 200 PaymentResponse |

### Delivery APIs

| Method/path | Purpose and authorization | Request | Response |
|---|---|---|---|
| GET /api/v1/delivery-partners/available | List available tenant drivers; SCOPE_delivery:read | None | 200 array of DriverResponse |
| POST /api/v1/delivery-partners | Create driver; SCOPE_delivery:write | CreateDriverRequest | 201 DriverResponse + Location |
| POST /api/v1/shipments/{shipmentId}/assignments | Assign; SCOPE_delivery:write; Idempotency-Key required | AssignDriverRequest{driverId} | 201 AssignmentResponse + Location |
| PATCH /api/v1/delivery-assignments/{assignmentId}/status | Transition; SCOPE_delivery:write | UpdateAssignmentRequest{status,reason} | 200 AssignmentResponse |
| POST /api/v1/shipments/{shipmentId}/proof-of-delivery | Save s3:// reference; only generic authenticated access is explicitly configured | ProofOfDeliveryRequest{objectReference} | 200 AssignmentResponse |

### Tracking and operations APIs

| Method/path | Purpose and authorization | Request | Response |
|---|---|---|---|
| POST /api/v1/tracking/location-updates | GPS ingestion; SCOPE_tracking:write and matching driver_id/assignment | LocationUpdateRequest | 202 LocationResponse |
| GET /api/v1/shipments/{shipmentId}/tracking | Latest 100 points of active session; SCOPE_tracking:read | UUID path | 200 array of LocationResponse |
| GET /actuator/health and /actuator/health/** | Public health/readiness endpoint | None | Actuator health JSON |

### Request and response examples

Create customer request:

~~~json
{
  "customerCode": "CUST-1001",
  "name": "Example Customer",
  "email": "customer@example.test",
  "phone": "+1-555-0100"
}
~~~

CustomerResponse shape:

~~~json
{
  "id": "e5a8ebbb-70c3-4aef-9717-453efc945c07",
  "customerCode": "CUST-1001",
  "name": "Example Customer",
  "email": "customer@example.test",
  "phone": "+1-555-0100",
  "status": "ACTIVE",
  "createdAt": "2026-12-01T08:00:00Z"
}
~~~

Create order request (header Idempotency-Key: order-001):

~~~json
{
  "customerId": "ba640cb6-342b-46fb-a47e-63c844e94bf1",
  "destinationAddressId": "22fe4f96-3527-4b54-9a12-7697ac994b86",
  "originWarehouseId": "95e6c856-54bc-4966-ae79-0dc9feae34aa",
  "currency": "USD",
  "tax": 2.5000,
  "items": [
    {"sku": "BOX-01", "description": "Shipping box", "quantity": 2, "unitPrice": 10.0000}
  ]
}
~~~

OrderResponse fields: id, orderNumber, customerId, status, currency, subtotal, tax, total, items, shipments, createdAt. ShipmentResponse includes address snapshot and shipment status. There is no order-history read route.

Error response generated for validation failure:

~~~json
{
  "type": "about:blank",
  "title": "Validation failed",
  "status": 400,
  "detail": "One or more fields are invalid.",
  "instance": "/api/v1/customers",
  "code": "VALIDATION_ERROR",
  "correlationId": "e5a8ebbb-70c3-4aef-9717-453efc945c07",
  "fieldErrors": [{"field": "name", "message": "must not be blank"}]
}
~~~

There are 29 REST mappings in the controllers. No login/register/refresh/logout, shipment list/get, customer delete, refund, notification, support or reporting endpoint was found.

## 7. Controller Inventory

| Controller | Mapping count | Responsibility | Service |
|---|---:|---|---|
| TenantController | 4 | Tenant and membership operations | TenantService |
| CustomerController | 4 | Customer create/list/get/update | CustomerService |
| CustomerAddressController | 4 | Address create/list/update/delete | CustomerAddressService |
| OrderController | 2 | Order create/read | OrderService |
| ShipmentController | 1 | Shipment cancel | OrderService |
| WarehouseController | 3 | Warehouse create, inventory read, stock adjustment | InventoryService |
| InventoryReservationController | 2 | Reserve/release stock | InventoryService |
| PaymentController | 2 | Simulate/read payment | PaymentService |
| DriverController | 2 | Create/list available drivers | DeliveryService |
| DeliveryAssignmentController | 3 | Assign, status transition, proof reference | DeliveryService |
| TrackingController | 2 | Location ingestion/history | TrackingService |

Total: 11 controllers and 29 mappings. Actuator mappings are framework-provided and excluded.

## 8. Service Layer Documentation

There are eight concrete @Service classes and no service interfaces.

| Service | Public operations and business responsibility | Dependencies/rules |
|---|---|---|
| TenantService | create, get, updateStatus, addMember | TenantRepository, TenantMembershipRepository, TenantContext; checks membership uniqueness and caller tenant/admin access |
| CustomerService | create, list, get, update | CustomerRepository and TenantAccessGuard; tenant from JWT; list sorted by createdAt descending; patch changes non-null name/email/phone |
| CustomerAddressService | create, list, get, update, delete | Customer and address repositories, TenantAccessGuard; validates ownership and coordinate pair |
| OrderService | create, get, cancelShipment | Order/customer/address/shipment/outbox collaborators; hashes request, calculates 4-place decimal totals, snapshots destination, creates event; state transitions and tenant-scoped lookup |
| InventoryService | createWarehouse, getInventory, adjustStock, reserve, reserveForOrderEvent, publishRejected, releaseReservation | Warehouse/item/reservation/movement/outbox repositories; duplicate SKU detection, idempotent reservation replay, conditional quantity updates; expiration set 15 minutes |
| PaymentService | simulate, get | Payment/order/outbox repositories and guard; order must be PAYMENT_PENDING with exact amount/currency; simulation only |
| DeliveryService | createDriver, availableDrivers, assign, update, submitProof, submitProofForShipment | Driver/assignment/shipment/outbox repositories; idempotent assignment, eligible order state, active-assignment check, driver status, s3:// reference |
| TrackingService | ingest, history | Assignment/session/location repositories, Redis, STOMP, outbox and guard; validates assigned driver, coordinate DTO and temporal order; persists location |

### Service inputs and outputs

| Service operations | Inputs | Outputs / effects |
|---|---|---|
| TenantService.create / updateStatus / addMember / get | Tenant request records; tenant/user UUIDs; role/status enums | Tenant or membership entity; tenant/admin checks and uniqueness conflict |
| CustomerService.create / list / get / update | Customer request records; customer UUID; page and size | Customer entity or Page<Customer>; tenant-scoped persistence |
| CustomerAddressService.create / list / get / update / delete | Customer/address UUIDs; address request records | Address entity, List<CustomerAddress>, or void; validates ownership and coordinate pair |
| OrderService.create / get / cancelShipment | CreateOrderRequest, idempotency key, correlation ID; order/shipment UUID; cancellation reason | CustomerOrder with items/shipment or void; writes status history and outbox rows |
| InventoryService.createWarehouse / getInventory / adjustStock / reserve / releaseReservation | Warehouse/stock/reservation request records; UUIDs; idempotency key | Warehouse, InventoryItem list/item, reservation list, or void; writes movements/events |
| PaymentService.simulate / get | SimulatePaymentRequest, idempotency key, correlation ID; payment UUID | PaymentTransaction; persists simulated result and event |
| DeliveryService.createDriver / availableDrivers / assign / update / submitProof | Driver request; shipment/driver/assignment UUIDs; key/status/reason/proof URI | Driver, driver list or DeliveryAssignment; assignment writes outbox event |
| TrackingService.ingest / history | LocationUpdateRequest and correlation ID; shipment UUID | LocationResponse or List<LocationResponse>; writes history/cache/broadcast/outbox |

Additional application components: TenantAccessGuard is a @Component; OrderEventPublisher is a scheduled component; OrderCreatedInventoryConsumer and PaymentOutcomeConsumer are Kafka components, not service beans.

## 9. Repository Layer Documentation

There are 16 Spring Data repository interfaces:

| Repository | Entity | Custom operations |
|---|---|---|
| TenantRepository | Tenant | Standard CRUD; no declared custom query |
| TenantMembershipRepository | TenantMembership | existsByTenantIdAndUserId |
| CustomerRepository | Customer | findByTenantIdAndId; findAllByTenantId |
| CustomerAddressRepository | CustomerAddress | findAllByTenantIdAndCustomerId; findByTenantIdAndCustomerIdAndId |
| CustomerOrderRepository | CustomerOrder | findByTenantIdAndId; findByTenantIdAndIdempotencyKey; both fetch items/shipments entity graph |
| ShipmentRepository | Shipment | findByTenantIdAndId with order/items/shipments entity graph |
| OutboxEventRepository | OutboxEvent | lockNextBatch: due unpublished rows, creation order, pessimistic lock and Pageable limit |
| WarehouseRepository | Warehouse | findByTenantIdAndId; existsByTenantIdAndCode |
| InventoryItemRepository | InventoryItem | findAllByTenantIdAndWarehouseId; findByTenantIdAndWarehouseIdAndSku; reserveIfAvailable; issueIfAvailable; releaseReservation |
| InventoryReservationRepository | InventoryReservation | findAllByTenantIdAndIdempotencyKey; findByTenantIdAndId |
| StockMovementRepository | StockMovement | Standard CRUD; no declared custom query |
| PaymentRepository | PaymentTransaction | findByTenantIdAndId; findByTenantIdAndIdempotencyKey |
| DriverRepository | Driver | findAllByTenantIdAndStatus; pessimistically locked findByTenantIdAndId |
| DeliveryAssignmentRepository | DeliveryAssignment | findByTenantIdAndIdempotencyKey; findByTenantIdAndId; findByShipmentAndStatuses; hasActiveAssignment; existsByTenantIdAndShipmentIdAndDriverIdAndStatusIn |
| TrackingSessionRepository | TrackingSession | findFirstByTenantIdAndShipmentIdAndStatusOrderByStartedAtDesc |
| LocationUpdateRepository | LocationUpdate | findFirstByTenantIdAndTrackingSessionIdOrderByRecordedAtDesc; findByTenantIdAndTrackingSessionIdOrderByRecordedAtDesc |

Inherited JpaRepository methods provide CRUD and are excluded from custom-query counts.

## 10. Entity, DTO and Model Documentation

### JPA entities

The 19 entity classes and main fields are:

| Entity/table | Java fields and relationships |
|---|---|
| Tenant | id UUID, name String, status TenantStatus, createdAt/updatedAt Instant |
| TenantMembership | id, tenantId, userId UUID, role TenantRole, status MembershipStatus, createdAt; DB FK to tenant |
| Customer | id, tenantId UUID, customerCode/name/email/phone String, status CustomerStatus, timestamps |
| CustomerAddress | id, tenantId/customerId UUID, addressType AddressType, line1/line2/city/state/postalCode/countryCode String, latitude/longitude Double; DB FK to customer |
| CustomerOrder | id, tenantId/customerId UUID, orderNumber/currency/idempotencyKey/requestHash String, status OrderStatus, subtotal/tax/total BigDecimal, timestamps, version; owns items, shipments, order history |
| OrderItem | id, tenantId UUID, sku/description String, quantity int, unitPrice/lineTotal BigDecimal; DB FK to order |
| Shipment | id, tenantId UUID, shipmentNumber/destinationAddressSnapshot String, originWarehouseId UUID, status ShipmentStatus, timestamps, version; DB FK to order; has history |
| OrderStatusHistory | id, tenantId UUID, old/new OrderStatus, changedBy/reason String, occurredAt; DB FK to order |
| ShipmentStatusHistory | id, tenantId UUID, old/new ShipmentStatus, changedBy/reason String, occurredAt; DB FK to shipment |
| OutboxEvent | eventId/aggregateId UUID, eventType/topic/payload/lastError String, createdAt/nextAttemptAt/publishedAt Instant, attempts int |
| Warehouse | id/tenantId UUID, code/name/address String, status WarehouseStatus, timestamps |
| InventoryItem | id/tenantId/warehouseId UUID, sku String, quantityOnHand/quantityReserved/version long; DB FK to warehouse |
| InventoryReservation | id/tenantId/shipmentId/warehouseId UUID, sku/idempotencyKey String, quantity long, status ReservationStatus, expiresAt/createdAt Instant; DB FK to warehouse |
| StockMovement | id/tenantId/warehouseId/referenceId UUID, sku/referenceType String, movementType StockMovementType, quantity long, occurredAt Instant; DB FK to warehouse |
| PaymentTransaction | id/tenantId/orderId UUID, amount BigDecimal, currency/transactionReference/providerReference/idempotencyKey/requestHash String, status PaymentStatus, simulated boolean, timestamps |
| Driver | id/tenantId UUID, displayName/contactReference String, status DriverStatus |
| DeliveryAssignment | id/tenantId/shipmentId/driverId UUID, status AssignmentStatus, idempotencyKey/proofOfDeliveryReference/failureReason String, assigned/accepted/completed/created/updated timestamps, version; DB FK to driver |
| TrackingSession | id/tenantId/shipmentId/driverId UUID, status TrackingStatus, startedAt/endedAt Instant |
| LocationUpdate | id/tenantId/trackingSessionId UUID, latitude/longitude double, accuracyMeters Double, recordedAt/receivedAt Instant; DB FK to tracking session |

Order, shipment, assignment and tracking entities implement state transition logic in the domain. Order and shipment status changes create history entries. Tenant-owned IDs that cross module boundaries are often scalar references rather than database foreign keys.

### Enum values

Sixteen enum declarations exist:

- AddressType: HOME, BUSINESS, OTHER. CustomerStatus: ACTIVE, INACTIVE.
- TenantRole: TENANT_ADMIN, CUSTOMER, DELIVERY_PARTNER, WAREHOUSE_MANAGER, SUPPORT_AGENT. TenantStatus: ACTIVE, SUSPENDED. MembershipStatus: ACTIVE, SUSPENDED.
- OrderStatus: CREATED, PAYMENT_PENDING, CONFIRMED, PROCESSING, READY_FOR_DISPATCH, DISPATCHED, IN_TRANSIT, DELIVERED, PAYMENT_FAILED, CANCELLED, DELIVERY_FAILED, RETURN_INITIATED, RETURNED.
- ShipmentStatus: CREATED, READY_FOR_DISPATCH, DISPATCHED, IN_TRANSIT, DELIVERED, CANCELLED, DELIVERY_FAILED, RETURN_INITIATED, RETURNED.
- WarehouseStatus: ACTIVE, INACTIVE. ReservationStatus: ACTIVE, CONFIRMED, RELEASED, EXPIRED. StockMovementType: RECEIPT, ISSUE, RESERVATION, RESERVATION_RELEASE. StockAdjustmentType: RECEIVE, ISSUE.
- PaymentOutcome: SUCCESS, FAILURE. PaymentStatus: CREATED, PENDING, SUCCESSFUL, FAILED, CANCELLED, REFUND_PENDING, REFUNDED.
- DriverStatus: AVAILABLE, BUSY, INACTIVE. AssignmentStatus: ASSIGNED, ACCEPTED, PICKED_UP, IN_TRANSIT, OUT_FOR_DELIVERY, DELIVERED, REJECTED, FAILED, RESCHEDULED, RETURNED.
- TrackingStatus: ACTIVE, ENDED.

### API request/response records

There are 36 Java record declarations in API packages, counting nested records and problem records.

| File/group | Record names and fields |
|---|---|
| TenantRequests | CreateTenantRequest(name); UpdateTenantStatusRequest(status); AddTenantMemberRequest(userId,role) |
| TenantResponse | TenantResponse(id,name,status,createdAt,updatedAt); MemberResponse(id,tenantId,userId,role,status,createdAt) |
| CustomerRequests | CreateCustomerRequest(customerCode,name,email,phone); UpdateCustomerRequest(name,email,phone) |
| Customer responses | CustomerResponse(id,customerCode,name,email,phone,status,createdAt); CustomerAddressResponse(id,customerId,addressType,address lines,city,state,postalCode,countryCode,latitude,longitude) |
| AddressRequests | CreateAddressRequest and UpdateAddressRequest contain address type, address lines, city/state/postal/country and optional coordinate pair |
| OrderRequests | CreateOrderRequest(customerId,destinationAddressId,originWarehouseId,currency,tax,items); OrderItemRequest(sku,description,quantity,unitPrice) |
| OrderResponse | OrderResponse and nested OrderItemResponse / ShipmentResponse |
| ShipmentController | CancelShipmentRequest(reason) |
| InventoryRequests | CreateWarehouseRequest(code,name,address); StockAdjustmentRequest(sku,quantity,type); ReserveInventoryRequest(shipmentId,warehouseId,items); ReservationLineRequest(sku,quantity) |
| InventoryResponses | WarehouseResponse; InventoryItemResponse(sku,quantityOnHand,quantityReserved,available); ReservationResponse |
| PaymentRequests / response | SimulatePaymentRequest(orderId,amount,currency,outcome); PaymentResponse(id,orderId,amount,currency,status,transactionReference,simulated,createdAt) |
| DeliveryRequests | CreateDriverRequest(displayName,contactReference); AssignDriverRequest(driverId); UpdateAssignmentRequest(status,reason); ProofOfDeliveryRequest(objectReference) |
| DeliveryResponses | DriverResponse(id,displayName,status); AssignmentResponse(id,shipmentId,driverId,status,assignedAt,acceptedAt,completedAt,proofOfDeliveryReference) |
| Tracking API | LocationUpdateRequest(shipmentId,latitude,longitude,accuracyMeters,recordedAt); LocationResponse(shipmentId,latitude,longitude,accuracyMeters,recordedAt,receivedAt) |
| Problem API | ApiProblem(type,title,status,detail,instance,code,correlationId,fieldErrors); FieldError(field,message) |

Application-layer event records are not API DTOs and are not included in the 36 count.

## 11. Database Documentation

### Verification basis

This schema is inferred from 12 Flyway scripts and checked against entity annotations. It is not a live database dump. PostgreSQL-specific TIMESTAMPTZ, UUID, partial indexes and regex checks are used. Flyway is enabled and Hibernate uses ddl-auto=validate.

### Table inventory and key columns/constraints

All IDs are UUID primary keys unless stated. Enums are stored as VARCHAR. Money uses NUMERIC(19,4).

| Table / migration | Columns and notable constraints/indexes |
|---|---|
| customer / V1 | id, tenant_id, customer_code VARCHAR(64), name VARCHAR(200), nullable email VARCHAR(320), nullable phone VARCHAR(32), status VARCHAR(16), created_at/updated_at TIMESTAMPTZ; unique tenant/code; status check; index tenant/created_at DESC |
| tenant / V2 | id, name VARCHAR(200), status VARCHAR(16), timestamps; status check |
| customer_address / V3 | id, tenant_id, customer_id FK customer, address_type VARCHAR(16), line1 VARCHAR(200), nullable line2 VARCHAR(200), city VARCHAR(100), nullable state VARCHAR(100), postal_code VARCHAR(24), country_code VARCHAR(2), nullable latitude/longitude DOUBLE PRECISION; type/country/coordinate/pair checks; index tenant/customer |
| tenant_membership / V4 | id, tenant_id FK tenant, user_id, role VARCHAR(24), status VARCHAR(16), created_at; unique tenant/user; role/status checks; index user_id |
| customer_order / V5 | id, tenant_id, order_number VARCHAR(32), customer_id, status VARCHAR(32), currency VARCHAR(3), subtotal/tax/total NUMERIC(19,4), idempotency_key VARCHAR(100), request_hash VARCHAR(64), timestamps, version BIGINT; tenant/order number and tenant/key uniques; status/currency/amount checks; tenant/created index |
| order_item / V5 | id, tenant_id, order_id FK customer_order cascade delete, sku VARCHAR(100), description VARCHAR(300), quantity INTEGER, unit_price/line_total NUMERIC(19,4); positive quantity/nonnegative prices |
| outbox_event / V6 | event_id, event_type/topic VARCHAR(100), aggregate_id, payload TEXT, created_at/next_attempt_at, nullable published_at, attempts INTEGER, nullable last_error VARCHAR(500); partial pending index |
| shipment / V7 | id, tenant_id, shipment_number VARCHAR(32), order_id FK customer_order cascade delete, nullable origin_warehouse_id, destination_address_snapshot TEXT, status VARCHAR(32), timestamps, version BIGINT; tenant/number unique, status check, tenant/created index |
| order_status_history / V8 | id, tenant_id, order_id FK customer_order cascade delete, nullable old_status, new_status, changed_by VARCHAR(200), nullable reason VARCHAR(500), occurred_at; tenant/order/time index |
| shipment_status_history / V8 | id, tenant_id, shipment_id FK shipment cascade delete, nullable old_status, new_status, changed_by, nullable reason, occurred_at; tenant/shipment/time index |
| warehouse / V10 | id, tenant_id, code VARCHAR(64), name VARCHAR(200), address VARCHAR(500), status VARCHAR(16), timestamps; unique tenant/code and status check |
| inventory_item / V10 | id, tenant_id, warehouse_id FK warehouse, sku VARCHAR(100), quantity_on_hand/reserved BIGINT, version BIGINT; unique tenant/warehouse/SKU; nonnegative quantities and reserved <= on-hand; tenant/warehouse index |
| inventory_reservation / V10 | id, tenant_id, shipment_id, warehouse_id FK warehouse, sku VARCHAR(100), quantity BIGINT, status VARCHAR(16), idempotency_key VARCHAR(100), nullable expires_at, created_at; unique tenant/key/SKU; positive quantity/status checks; tenant/shipment index |
| stock_movement / V10 | id, tenant_id, warehouse_id FK warehouse, sku VARCHAR(100), movement_type VARCHAR(24), quantity BIGINT, nullable reference_type VARCHAR(32)/reference_id UUID, occurred_at; positive quantity/type check; tenant/warehouse/time index |
| payment_transaction / V11 | id, tenant_id, order_id, amount NUMERIC(19,4), currency VARCHAR(3), status VARCHAR(24), transaction_reference VARCHAR(40), nullable provider_reference VARCHAR(80), simulated BOOLEAN, idempotency_key VARCHAR(100), request_hash VARCHAR(64), timestamps; unique transaction ref and tenant/key; amount/currency/status checks; simulated must be true; tenant/order/time index |
| driver / V12 | id, tenant_id, display_name/contact_reference VARCHAR(200), status VARCHAR(16); status check; tenant/status index |
| delivery_assignment / V12 | id, tenant_id, shipment_id, driver_id FK driver, status VARCHAR(24), idempotency_key VARCHAR(100), assigned_at, nullable accepted_at/completed_at, nullable proof_of_delivery_reference VARCHAR(500)/failure_reason VARCHAR(500), version BIGINT, timestamps; unique tenant/key; status check; partial unique active assignment per tenant/shipment; tenant/driver/time index |
| tracking_session / V13 | id, tenant_id, shipment_id, driver_id, status VARCHAR(16), started_at, nullable ended_at; status check and partial unique active tenant/shipment |
| location_update / V13 | id, tenant_id, tracking_session_id FK tracking_session cascade delete, latitude/longitude DOUBLE PRECISION, nullable accuracy_m DOUBLE PRECISION, recorded_at/received_at; coordinate/accuracy checks; tenant/session/recorded DESC index |

### Entity relationship diagram

Solid relationships are database foreign keys. Dashed relationships are logical IDs without DB-level FKs.

~~~mermaid
erDiagram
  TENANT ||--o{ TENANT_MEMBERSHIP : has
  CUSTOMER ||--o{ CUSTOMER_ADDRESS : has
  CUSTOMER_ORDER ||--o{ ORDER_ITEM : contains
  CUSTOMER_ORDER ||--o{ SHIPMENT : creates
  CUSTOMER_ORDER ||--o{ ORDER_STATUS_HISTORY : records
  SHIPMENT ||--o{ SHIPMENT_STATUS_HISTORY : records
  WAREHOUSE ||--o{ INVENTORY_ITEM : stores
  WAREHOUSE ||--o{ INVENTORY_RESERVATION : fulfills
  WAREHOUSE ||--o{ STOCK_MOVEMENT : records
  DRIVER ||--o{ DELIVERY_ASSIGNMENT : receives
  TRACKING_SESSION ||--o{ LOCATION_UPDATE : records
  CUSTOMER_ORDER }o..|| CUSTOMER : customer_id
  SHIPMENT }o..|| WAREHOUSE : origin_warehouse_id
  PAYMENT_TRANSACTION }o..|| CUSTOMER_ORDER : order_id
  DELIVERY_ASSIGNMENT }o..|| SHIPMENT : shipment_id
  INVENTORY_RESERVATION }o..|| SHIPMENT : shipment_id
  TRACKING_SESSION }o..|| SHIPMENT : shipment_id
~~~

Tenant ID columns generally are not foreign keys. No user-account table exists; tenant_membership.user_id is an external identity reference. Outbox rows have no foreign keys.

### Migration list

V1 customer, V2 tenant, V3 customer address, V4 membership, V5 order/order item, V6 outbox, V7 shipment, V8 order and shipment histories, V10 inventory, V11 payment, V12 delivery, V13 tracking. V9 is absent; the listed versions are otherwise ordered for Flyway. No V9 behavior can be inferred.

## 12. Authentication and Authorization

The application is a JWT OAuth2 resource server. It does not issue tokens, store passwords, or implement login, registration, logout or token refresh. Spring validates issuer and configured audience. Application claims include:

- scope, mapped by Spring to authorities such as SCOPE_orders:write;
- tenant_id, parsed as UUID by TenantContext;
- driver_id, parsed as UUID for GPS ingestion.

Authorization matchers:

| Route/method group | Required authority |
|---|---|
| GET /actuator/health/** | Public |
| POST /api/v1/tenants; PATCH /api/v1/tenants/*/status | SCOPE_platform:admin |
| POST /api/v1/tenants/*/members | SCOPE_tenants:members:write |
| GET /api/v1/customers/** | SCOPE_customers:read |
| POST /api/v1/customers; PATCH /api/v1/customers/**; POST/PATCH/DELETE customer addresses | SCOPE_customers:write |
| POST /api/v1/orders; POST shipment cancel | SCOPE_orders:write |
| GET /api/v1/orders/** | SCOPE_orders:read |
| POST /api/v1/warehouses; POST stock adjustment; POST/DELETE reservations | SCOPE_inventory:write |
| GET /api/v1/warehouses/** | SCOPE_inventory:read |
| POST /api/v1/payments; GET /api/v1/payments/** | SCOPE_payments:write / SCOPE_payments:read |
| GET /api/v1/delivery-partners/**; POST /api/v1/delivery-partners | SCOPE_delivery:read / SCOPE_delivery:write |
| POST shipment assignment; PATCH /api/v1/delivery-assignments/** | SCOPE_delivery:write |
| POST tracking location; GET shipment tracking | SCOPE_tracking:write / SCOPE_tracking:read |
| Any other route | Authenticated |

Services derive tenant from the verified JWT rather than request input. Tenant reads/member creation additionally allow a same-tenant user or platform admin. WebSocket SUBSCRIBE requests are checked against /topic/tenants/{tenantId}/shipments/{shipmentId} and the JWT principal tenant claim.

~~~mermaid
sequenceDiagram
  participant Client
  participant IdP as External JWT issuer
  participant Sec as Spring Security
  participant App as TenantContext / service
  participant DB as PostgreSQL
  Client->>IdP: Obtain token (external flow)
  IdP-->>Client: Signed JWT with issuer, audience, scope, tenant_id
  Client->>Sec: REST request with Bearer token
  Sec->>Sec: Validate token and required SCOPE_*
  Sec->>App: Authorized principal
  App->>DB: Tenant-scoped operation
  DB-->>Client: REST response
~~~

Token acquisition is not implemented here. WebSocket config expects an authenticated JwtAuthenticationToken as the STOMP user but no STOMP CONNECT authentication integration is present in this repository.

## 13. Business Workflows

### Order, inventory and payment

~~~mermaid
sequenceDiagram
  participant C as Client
  participant O as OrderController/OrderService
  participant DB as PostgreSQL and outbox
  participant P as Scheduled publisher
  participant K as Kafka
  participant I as Inventory consumer/service
  participant R as Order payment-result consumer
  participant Pay as Payment API
  C->>O: POST order with Idempotency-Key
  O->>O: Verify tenant-owned customer/address; compute totals/snapshot
  O->>DB: Save order, shipment, histories and OrderCreated outbox
  O-->>C: 201 OrderResponse
  P->>DB: Lock pending outbox rows
  P->>K: Publish order-created topic
  K->>I: OrderCreated
  I->>DB: Reserve inventory and write reservation result outbox
  P->>K: Publish InventoryReserved or InventoryRejected
  K->>R: Reservation result
  R->>DB: Set PAYMENT_PENDING or cancel order/shipment
  C->>Pay: POST simulated payment SUCCESS/FAILURE
  Pay->>DB: Save simulation and payment outcome outbox
  P->>K: Publish payment outcome
  K->>R: PaymentCompleted or PaymentFailed
  R->>DB: Set CONFIRMED or PAYMENT_FAILED
~~~

Order creation responds before the asynchronous inventory/payment work completes. The REST inventory reservation endpoint also exists independently.

### Tracking update

~~~mermaid
sequenceDiagram
  participant D as Driver client
  participant T as Tracking API/service
  participant DB as PostgreSQL
  participant R as Redis
  participant W as STOMP broker
  D->>T: POST location with JWT
  T->>T: Check tenant, driver assignment, coordinates and timestamp
  T->>DB: Find/create active session and save history point
  T->>R: Cache latest JSON for two hours (best effort)
  T->>W: Broadcast tenant/shipment topic (best effort)
  T->>DB: Save LocationUpdated outbox event
  T-->>D: 202 LocationResponse
~~~

### Assignment

A caller with delivery write scope submits shipment, driver and idempotency key. DeliveryService verifies active tenant, tenant-scoped shipment, order status CONFIRMED or READY_FOR_DISPATCH, absence of active assignment and driver availability; it marks the driver BUSY, saves the assignment and DeliveryAssigned outbox event. Assignment transition changes may make the driver AVAILABLE. A partial unique database index also limits active assignments per shipment.

## 14. Exception Handling and Validation

ApiExceptionHandler creates ApiProblem fields: type, title, status, detail, instance, code, correlationId, fieldErrors. Bean validation and parameter-format errors map to 400; missing resources to 404; idempotency, state, stock, payment and assignment conflicts to 409; tenant/tracking access errors to 403. Authentication failures are Spring Security responses, not necessarily ApiProblem. There is no catch-all translation for all runtime/database errors.

Validation/business constraints include:

- Bean Validation for required values, email, lengths, positive quantities, three-letter uppercase currencies, coordinate ranges and nested item validation.
- Address latitude/longitude must be both present or both absent; DB repeats this check.
- Pagination page is nonnegative and size is 1–100.
- Request idempotency headers are bounded to 100 characters on relevant endpoints.
- Order/payment requests are SHA-256 hashed; same key with different payload conflicts.
- Order monetary fields use BigDecimal scale four.
- Reservation rejects duplicate SKUs; conditional updates prevent stock going below availability.
- GPS rejects time >2 minutes in future, >1 hour old, or not newer than latest stored point.
- Delivery proof only checks s3:// prefix; object upload/inspection is not implemented.
- Entity state machines reject disallowed transitions.

Custom exceptions by area:

- Customer: CustomerNotFoundException, CustomerAddressNotFoundException.
- Tenant/platform: TenantNotFoundException, TenantAccessDeniedException, TenantMembershipAlreadyExistsException, TenantSuspendedException, TenantContextMissingException.
- Order: OrderNotFoundException, ShipmentNotFoundException, IdempotencyConflictException, InvalidOrderTransitionException, InvalidShipmentTransitionException.
- Inventory: WarehouseNotFoundException, WarehouseCodeConflictException, ReservationConflictException, ReservationNotFoundException, InsufficientInventoryException.
- Payment: PaymentNotFoundException, PaymentConflictException.
- Delivery: DeliveryNotFoundException, AssignmentConflictException, DriverUnavailableException, InvalidAssignmentTransitionException.
- Tracking: StaleLocationException, TrackingAccessDeniedException, TrackingSessionNotFoundException.
- WebSocket subscription rejection uses Spring AccessDeniedException.

## 15. External Integrations

| Integration | Purpose and implementation | Limitations |
|---|---|---|
| PostgreSQL | Durable storage, constraints and Flyway migrations | Local Compose image PostgreSQL 17 |
| Kafka | Outbox messages and order/inventory/payment listeners | Local image Kafka 3.9.1; no schema registry or DLQ implementation found |
| Redis | Latest GPS JSON cache with two-hour TTL | Best-effort; Postgres remains tracking history |
| OIDC/JWT issuer | Validates API bearer tokens | External; provider deployment and token issuance absent |
| STOMP/WebSocket | Live tracking push | In-process simple broker; no external broker relay |
| AWS S3 | Proof-of-delivery reference format | Only validates s3:// and stores reference; no SDK or object operation |

No real payment provider, email/SMS/push provider, mapping/routing service, monitoring exporter, or analytics integration was found.

## 16. Configuration and Environment Variables

Configuration files: backend/src/main/resources/application.yaml; root docker-compose.yml; backend/pom.xml. No application profile-specific YAML files were found.

| Variable/property | Default | Purpose |
|---|---|---|
| FLEETPULSE_DATABASE_URL | jdbc:postgresql://localhost:5432/fleetpulse | JDBC URL |
| FLEETPULSE_DATABASE_USERNAME | fleetpulse | PostgreSQL username |
| FLEETPULSE_DATABASE_PASSWORD | Local development setting (value intentionally omitted) | PostgreSQL password |
| FLEETPULSE_KAFKA_BOOTSTRAP_SERVERS | localhost:9092 | Kafka address |
| FLEETPULSE_REDIS_HOST | localhost | Redis hostname |
| FLEETPULSE_REDIS_PORT | 6379 | Redis port |
| FLEETPULSE_JWT_ISSUER_URI | http://localhost:8081/realms/fleetpulse | Expected token issuer |
| FLEETPULSE_JWT_AUDIENCE | fleetpulse-api | Expected JWT audience |
| fleetpulse.websocket.allowed-origin | http://localhost:5173 | Browser origin allowed at STOMP endpoint |
| fleetpulse.outbox.poll-delay-ms | 1000 | Scheduled outbox poll delay |
| HTTP port | Spring default 8080 | No server.port override |

There is no explicit REST CORS configuration; the origin property applies to WebSocket registration. Development credentials are not appropriate for deployment; use external secret management.

## 17. Frontend Documentation

frontend/fleetpulse-ui exists but is empty. No package manifest, page, component, route, API client, state management or auth handling was found. The docs describe React as a product target, but no frontend implementation or executable command exists.

## 18. Build, Installation and Execution

Prerequisites: JDK 21, installed Maven, and running PostgreSQL/Kafka/Redis. Authenticated API use also requires an issuer with expected issuer/audience and token claims/scopes.

Local dependencies from repository root:

~~~bash
docker compose up -d
docker compose ps
~~~

Compose configures a local PostgreSQL 17 database and credentials, PostgreSQL port 5432, Kafka 3.9.1 at 9092 and Redis 7 at 6379. The actual local password is intentionally not repeated here. Flyway applies migrations during app startup.

Run backend:

~~~bash
cd backend
mvn spring-boot:run
~~~

Or from repository root:

~~~bash
mvn -f backend/pom.xml spring-boot:run
~~~

Health check: GET http://localhost:8080/actuator/health.

Build/test:

~~~bash
mvn -f backend/pom.xml -DskipTests package
mvn -f backend/pom.xml test
~~~

The wrapper scripts have no checked-in wrapper configuration, so installed Maven is the verifiable path. The Spring context test needs a working datasource/Flyway setup unless configuration is externally overridden; no embedded DB/test profile is present.

No frontend build can be described because its source and manifest are absent. No application Dockerfile, Kubernetes manifest, Terraform/CDK, or production deployment configuration was found. Compose describes local dependency services, not a packaged backend deployment.

## 19. Testing Documentation

- Test dependencies: Spring Boot test starters for JPA, Kafka, Security, Validation and Web MVC; JUnit Jupiter is used by the test source.
- Test classes: one, FleetpulseApplicationTests.
- Test methods: one, contextLoads annotated SpringBootTest; only checks that application context starts.
- No unit, repository, API, authorization, multi-tenant, messaging, performance, UI or end-to-end test classes exist in backend/src/test.
- docs/05-testing/test-strategy.md describes target scenarios and performance thresholds; these are not evidence of implemented tests or measured performance.
- Run: mvn -f backend/pom.xml test.
- No coverage report was found; no coverage percentage is claimed.

## 20. Current Implementation Status

### Implemented

- Spring Boot backend, health endpoint configuration, JWT resource-server baseline, tenant context, correlation ID and problem response.
- Tenant/membership persistence; customer/address create, list, read/update/delete slices.
- Order creation/read/cancel with state/history rules, idempotency and outbox.
- Warehouse, stock adjustment, reservation/release, movement history and order-created consumer.
- Simulated payment attempt/read and outcome event.
- Driver/assignment lifecycle and S3 reference storage.
- GPS ingestion/history with Redis, STOMP and outbox.
- Twelve Flyway migrations for 19 mapped tables.

### Partial end-to-end capabilities / source observations

- Order events progress order to PAYMENT_PENDING and then CONFIRMED/PAYMENT_FAILED; no implemented delivery event consumer advances order/shipment through delivery completion.
- Reservations have 15-minute expires_at values, but no expiration scheduler; payment result handling does not confirm or release stock reservations.
- OrderService.cancelShipment writes two ShipmentStatusChanged outbox records for the same cancellation operation.
- Tracking creates ACTIVE sessions; no current service operation ends a session, while the DB permits only one active session per tenant/shipment.
- PaymentStatus includes refund states, but no refund operation exists.
- Driver/assignment history table is absent; status history exists for orders and shipments only.
- Proof-of-delivery route has no explicit SCOPE_delivery:write matcher and therefore falls through to generic authenticated access.
- No local JWT issuer, token generation, scope provisioning or STOMP CONNECT authentication integration is present.
- Cancellation creates a random correlation ID rather than forwarding the HTTP correlation ID.
- One context test does not verify business rules or tenant isolation.

### Planned in design documents, absent from implementation

Requirements/design materials describe identity service, API gateway, notifications, customer support, reporting projections/dashboards, login/token lifecycle, production monitoring and deployment automation. Corresponding source files are absent. The code is one Spring application rather than the target suite of independently owned services. There is no React UI, real payment processor, S3 client, notification provider or production infrastructure code.

These are source-level observations, not claims that future project plans have been cancelled.

## 21. Project Statistics and Inventory

| Inventory | Count | Method |
|---|---:|---|
| Business modules | 7 | Tenant, Customer, Order, Inventory, Payment, Delivery, Tracking; platform is shared infrastructure |
| Controllers | 11 | REST controller classes in functional API packages |
| REST endpoints | 29 | Explicit HTTP mapping methods; inherited/framework endpoints excluded |
| Service interfaces | 0 | No application service interfaces |
| Service implementations / @Service beans | 8 | Concrete annotated classes |
| Repository interfaces | 16 | Spring Data repository interfaces |
| JPA entities | 19 | Classes annotated @Entity |
| API DTO/model records | 36 | Records under API packages, including nested records/problem models |
| Enum declarations | 16 | Enums in API/domain sources |
| Database tables | 19 inferred | CREATE TABLE statements in Flyway migrations; not live-verified |
| Frontend pages/components | 0 found | Empty frontend directory |
| Test classes | 1 | Java test class under backend/src/test |
| Production Java source files | 123 | Files under backend/src/main/java |
| Flyway migrations | 12 | SQL files under db/migration |

### Verification notes

- API methods/paths were enumerated from mapping annotations and checked against SecurityConfiguration.
- Entities were counted from @Entity annotations; migration table inventory was checked against CREATE TABLE statements.
- DTO/enums counts include nested records and InventoryRequests.StockAdjustmentType.
- Schema is migration-derived, not inspected from a running database.
- frontend, gateway, identity-service, infra and scripts scaffold directories contain no files.
- Versions not explicit in backend/pom.xml are Boot-managed and are not independently pinned here.
- No secrets are exposed. Examples use synthetic IDs and addresses.
- Mermaid diagrams describe current code paths conceptually, not a verified deployed topology.
