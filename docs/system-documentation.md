# LuxeStay System Documentation

## 1. System overview

LuxeStay is a hotel discovery and booking project with two related applications in one repository:

1. **Django booking simulator** — the original luxury-styled demonstration site. It uses fictional Philippine hotels, Python-defined room and price data, Django templates, local static images, and Django sessions. It does not take real payments or use customer accounts.
2. **New booking system** — a staged full-stack application with a React website, Django catalog and public booking API, a Spring Boot account and operations API, and PostgreSQL. It supports account, inventory, booking, payment, and staff workflows when the required services and environment settings are configured.

The two applications share a repository but have different data sources and run modes. The simulator is useful for viewing the fictional catalog and classic booking flow. The newer system is intended for database-backed hotel operations; it shows an empty catalog until an operator adds hotel and room inventory.

## 2. Main capabilities

### Django simulator

- Searches and filters fictional hotels in the Philippines by destination and nightly price.
- Shows hotel information, maps, nearby places, room descriptions, amenities, bed details, guest capacity, and image galleries.
- Offers Standard, Deluxe, and Signature Suite room choices with separate room photo galleries.
- Supports date and guest selection, a PHP price breakdown, booking confirmation, My Bookings, and cancellation.
- Keeps sample booking data in the browser session. Temporary availability holds are held in server memory and are cleared when the server restarts.
- Uses fictional sample rates and properties. It is a demonstration, not a live hotel inventory or payment service.

### New booking system

- React + TypeScript progressive web app for hotel discovery, room details, account access, customer bookings, and staff operations.
- Django REST API for the public hotel/room catalog, availability, booking quotes, reservation creation, and booking status.
- Spring Boot REST API for authentication, customer and staff operations, payments, refunds, support, policies, and audit history.
- PostgreSQL database with Flyway-managed schema migrations.
- Room inventory is tracked by physical room units, with database transactions and constraints to prevent overlapping active reservations.
- Online checkout is routed through PayMongo. The server confirms payment only after validating a signed webhook. Cash bookings remain pending until staff verification or hold expiry.
- Email and SMS notifications can be delivered when SMTP and Semaphore settings are supplied.
- Room images can be stored as secure URLs or uploaded to Cloudinary. Environment credentials are required for uploads.
- Room access codes are disabled by default. The documented workflow requires encrypted storage and staff confirmation that the physical lock has been configured before a code is sent to a guest.

## 3. Technology

| Area | Technology |
| --- | --- |
| Simulator site | Python, Django, HTML templates, CSS, vanilla JavaScript |
| New website | React, TypeScript, Vite, React Router, React Query, PWA support |
| Public booking API | Django REST endpoints |
| Account and operations API | Java 17+, Spring Boot, Spring Security, JPA/Hibernate |
| Database | PostgreSQL |
| Schema migrations | Flyway |
| Payments | PayMongo integration with signed webhook verification |
| Local services | Docker Compose |

## 4. Architecture and request flow

```text
Customer browser
  ├── Django simulator pages (templates and session-based sample bookings)
  └── React PWA
       ├── Django API: catalog, availability, quote, reservation, booking status
       └── Spring API: accounts, customer dashboard, staff/admin, payment operations
              └── PostgreSQL (shared booking and account data)

PayMongo ── signed webhook ──> Spring payment handler ──> booking/payment state
SMTP / Semaphore <── notification worker
Cloudinary <── room image uploads from admin tools
```

The browser presents information and submits requests. The server is responsible for validating dates and guest counts, calculating quotes and refunds, checking room availability, and changing payment or booking state. A payment return/redirect in the browser is not proof of payment; the signed provider webhook is the source of truth.

## 5. Typical customer workflows

### Simulator booking

1. Search for a destination and choose dates and guest counts.
2. Open a hotel page and compare available room types, photos, amenities, nearby places, and rates.
3. Select a room and review the PHP estimate.
4. Submit the sample booking and view the confirmation or My Bookings page.
5. Cancel a sample booking to release its temporary in-memory date hold.

Simulator reservations are examples only. They do not charge a customer, notify a real hotel, or guarantee a real room.

### New system booking

1. The customer browses configured hotel and room inventory and requests availability for a date range.
2. The API returns a server-calculated quote and the customer submits required booking details and consent.
3. For online checkout, the customer completes the payment provider flow. The booking becomes paid/confirmed only after a valid signed webhook is processed.
4. For cash, the reservation stays pending while the configured hold is active. Staff must confirm received cash before the hold expires.
5. The customer can view eligible reservations in the account dashboard, request cancellation or a date change, and review receipts or refund status.

## 6. Staff and administrator workflows

Trusted staff and administrators use the staff workspace to manage hotel details, rooms, physical room units, images, bed configurations, amenities, blocked dates, bookings, and support requests. Administrators can manage operational and cancellation policies, review payments and refunds, and inspect audit records. Staff roles cannot be created through public customer registration; an authorized operator provisions them.

Some operational workflows require a human action. In particular, this MVP does not connect to a smart-lock vendor: staff must configure the physical lock and confirm the setup before access-code delivery can proceed. The access-code feature remains off unless the necessary encryption settings and operations process are configured.

## 7. Project layout

```text
LuxeStay/
├── backend/                         Spring Boot API, Django API package, migrations, tests
│   ├── src/main/java/               Spring controllers, services, models, repositories
│   └── src/main/resources/db/       Flyway database migrations
├── booking/                         Django simulator domain, views, and tests
├── docs/                            System, architecture, and API documentation
├── frontend/                        React + TypeScript website and UI tests
├── luxestay/                        Django settings and URL configuration
├── static/                          Simulator CSS, JavaScript, maps, and local images
│   └── images/hotels/<hotel>/<room>/ Local simulator room galleries
├── templates/                       Django simulator page templates
├── compose.yaml                     Local PostgreSQL and application services
├── manage.py                        Django management entry point
├── requirements.txt                 Python dependencies
└── README.md                        Setup notes and detailed run instructions
```

### Room photos

Simulator room galleries use local files under:

```text
static/images/hotels/<hotel-slug>/<room-type>/
```

The room types are `standard`, `deluxe`, and `suite`. Each gallery has `bedroom.jpg`, `bathroom.jpg`, `living-area.jpg`, `view.jpg`, and `amenities.jpg`. Hotel and room data, including each gallery path and its labels, are assembled in `booking/domain.py`. The destination folders contain the hotel-specific photo files. If a photo is absent, the simulator has a placeholder fallback.

The newer database-backed system stores room image records in PostgreSQL and can use HTTPS image URLs or Cloudinary uploads. Its images are managed separately from the simulator's local galleries.

## 8. Run the system

Run commands from the project root unless a command changes directories.

### Run the Django simulator

Requirements: Python 3.10 or newer.

```powershell
python -m venv .venv
.\.venv\Scripts\Activate.ps1
python -m pip install -r requirements.txt
python manage.py runserver 8001
```

Open `http://127.0.0.1:8001`. Port `8001` is used here to avoid a collision with the Docker Compose frontend, which maps to host port `8000` by default. To use Django's normal port instead, run `python manage.py runserver` and open `http://127.0.0.1:8000`, provided that port is available.

### Run the full system with Docker Compose

Requirements: Docker Desktop and its Compose support.

```powershell
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
docker compose up --build
```

The Compose frontend is available at `http://localhost:8000`. Supporting services are Spring Boot at `http://localhost:8080`, Django API at `http://localhost:8081`, and PostgreSQL at `localhost:5432`. The Compose frontend and the Django simulator share the default host port `8000`, so they cannot both bind to it at the same time. Use `8001` for the simulator when the full Compose stack is running.

To stop the services, press `Ctrl+C` in the Compose terminal or run:

```powershell
docker compose down
```

This leaves the PostgreSQL data volume in place. To remove local data too, Docker's volume removal must be requested explicitly; it is not part of the normal stop command.

### Run the React frontend without Docker

Start its API/database dependencies separately, then open another terminal:

```powershell
cd frontend
npm install
npm run dev
```

Vite prints the local development URL, usually `http://localhost:5173`. Its development proxy is configured for the Spring API. Use Docker Compose for the complete local stack unless you have separately started all required backend services.

## 9. Environment configuration and secrets

`.env.example` lists supported local settings. Create a private `.env` for local use and never commit real credentials. Important settings include:

- Database: `POSTGRES_PASSWORD` and Django database connection settings.
- Django: `DJANGO_SECRET_KEY`, `DJANGO_DEBUG`, and `DJANGO_ALLOWED_HOSTS`.
- Authentication: `AUTH_JWT_SECRET`, `AUTH_OTP_PEPPER`, Google client IDs, and cookie security settings.
- Payments: `PAYMONGO_SECRET_KEY`, `PAYMONGO_WEBHOOK_SECRET`, and `APP_BOOKING_STATUS_SECRET`.
- Email and SMS: SMTP credentials and Semaphore API settings.
- Image uploads: Cloudinary account credentials.
- Room access: `ACCESS_CODE_ENABLED` and a base64-encoded 32-byte `ROOM_ACCESS_ENCRYPTION_KEY`.

Use PayMongo test credentials during development. A payment webhook requires a publicly reachable HTTPS endpoint, so a local-only URL cannot receive provider callbacks. Do not paste real secret values into source files, screenshots, documentation, or version control.

## 10. Verification commands

```powershell
# Django simulator checks
python manage.py test booking

# React UI tests and checks
cd frontend
npm test
npm run lint
npm run build

# Spring Boot tests
cd ..\backend
mvn test
```

PostgreSQL-backed concurrency and provider integration checks require the relevant services and credentials. Passing local unit tests does not confirm a live payment provider, email/SMS delivery, Cloudinary upload, or physical room-lock setup.

## 11. Known limits and deployment notes

- Simulator hotels and room details are fictional. Simulator pricing and availability are demonstration data, not real inventory.
- The simulator's temporary overlap holds live in process memory; restarting Django clears them.
- The new system's catalog stays empty until an operator configures hotel and room inventory in the database.
- Live payment, notifications, image hosting, and room-access workflows require their provider settings and operational setup.
- Do not deploy development secrets, debug mode, or the default local database password to a public environment.
- Configure production HTTPS, secure cookies, strong secrets, database backups, allowed hosts/CORS, payment webhooks, and provider credentials before launch.

## 12. Related documentation

- [README and run notes](../README.md)
- [Architecture and system assumptions](architecture.md)
- [REST API reference](api.md)
