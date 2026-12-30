# AutoOwner — Car Rental Owner Management System (Microservices)

A simple, modern Car Rental Management System built exclusively for the vehicle owner — now converted into a **simple Spring Boot microservices architecture** with database-per-service isolation, an API Gateway, and clean extension points for a payment gateway and Kafka later.

> Note: The original monolith is kept intact in `backend/` as a reference backup.

---

## 1. Microservices Architecture

```text
React Frontend (Vite :5173 / Nginx :80)
            │
            ▼  /api/**
   api-gateway (:8080)  [Spring Cloud Gateway]
   ├── /api/vehicles/**, /api/inspections/**, /api/photos/**, /api/uploads/**
   │        ──► fleet-service (:8081)    ──► fleet_db
   ├── /api/customers/**
   │        ──► customer-service (:8082) ──► customer_db
   ├── /api/rentals/**, /api/dashboard/**, /api/reports/**
   │        ──► rental-service (:8083)   ──► rental_db
   └── /api/payments/**
            ──► payment-service (:8084)  ──► payment_db
```

| Service | Port | Database | Responsibilities |
|---|---|---|---|
| `api-gateway` | `8080` | — | Single entry point, routing, CORS |
| `fleet-service` | `8081` | `fleet_db` | Vehicles, Inspections, Checklists, Photos, File uploads |
| `customer-service` | `8082` | `customer_db` | Customer records & stats lookup |
| `rental-service` | `8083` | `rental_db` | Rental lifecycle, Dashboard KPIs/charts, Comprehensive Reports |
| `payment-service` | `8084` | `payment_db` | Payments ledger (ready for Payment Gateway & Kafka) |

### Design Highlights
- **Database-per-Service**: Each service owns its own PostgreSQL database and Flyway migrations (no cross-service foreign keys).
- **Simple Sync Communication**: Uses Spring `RestClient` with env-configurable service URLs (no Eureka/Config Server bloat).
- **Frontend Unchanged**: `frontend/` still calls `/api/**` on port `8080` — routed transparently by `api-gateway`.
- **Event-Driven Ready**: Denormalized snapshot fields (`vehicleRegistration`, `customerName`, etc.) live in `rental_db` and `payment_db`, making it easy to swap sync calls for **Kafka** events later.
- **Delete & Cascade Support**: Customers and rentals can be deleted cleanly — deleting a customer cascades to its rentals, releases any active vehicle back to `AVAILABLE`, and removes linked payments/inspections/photos.

---

## 2. Project Structure

```text
car-rental-owner-management-system/
├── services/
│   ├── pom.xml                       # Multi-module parent POM
│   ├── api-gateway/                  # Spring Cloud Gateway (:8080)
│   ├── fleet-service/                # Vehicles, Inspections, Photos (:8081)
│   ├── customer-service/             # Customers (:8082)
│   ├── rental-service/               # Rentals, Dashboard, Reports (:8083)
│   └── payment-service/              # Payments Ledger (:8084)
├── frontend/                         # React 18 + Vite 6 + Tailwind CSS
├── docker/
│   ├── docker-compose.yml            # Full stack (Postgres + 5 services + Nginx)
│   ├── init-databases.sql            # Creates fleet_db, customer_db, rental_db, payment_db
│   ├── frontend.Dockerfile
│   └── nginx.conf                    # Proxies /api/ to api-gateway:8080
├── backend/                          # Original monolith (kept as reference)
└── README.md
```

---

## 3. Running with Docker Compose (Recommended)

```powershell
cd docker
docker compose up -d --build
```

Check containers:
```powershell
docker compose ps
```

- Frontend: `http://localhost`
- API Gateway: `http://localhost:8080/api/...`
- Actuator Health: `http://localhost:8080/actuator/health` (and ports `8081–8084`)

---

## 4. Running Locally (Without Docker)

### Prerequisites
- Java 21 or 25 JDK
- Node.js 18+ and npm
- PostgreSQL running on `localhost:5432` (default user `postgres`, password `postgres123`)

### 1. Create Databases in PostgreSQL
Run the SQL in `docker/init-databases.sql`:
```sql
CREATE DATABASE fleet_db;
CREATE DATABASE customer_db;
CREATE DATABASE rental_db;
CREATE DATABASE payment_db;
```

### 2. Start the Microservices
Run each service in its own terminal (using `backend\mvnw.cmd` or your installed `mvn`):
```powershell
cd services\fleet-service; ..\..\backend\mvnw.cmd spring-boot:run
cd services\customer-service; ..\..\backend\mvnw.cmd spring-boot:run
cd services\payment-service; ..\..\backend\mvnw.cmd spring-boot:run
cd services\rental-service; ..\..\backend\mvnw.cmd spring-boot:run
cd services\api-gateway; ..\..\backend\mvnw.cmd spring-boot:run
```

### 3. Start the Frontend
```powershell
cd frontend
npm install
npm run dev
```

Open `http://localhost:5173`. Vite proxies `/api/*` to `http://localhost:8080` (`api-gateway`).

---

## 5. Next Planned Enhancements
- Simple **Payment Gateway** integration inside `payment-service` (e.g. Razorpay/Stripe test mode or mock checkout + webhook).
- **Apache Kafka** messaging broker for async domain events (`rental.created`, `rental.completed`, `rental.deleted`, `payment.recorded`, `vehicle.status.updated`).
