# GaragePro — Smart Garage Management & Roadside Assistance Platform

Java 17 · Spring Boot 3.4 · Spring Security + JWT · Spring Data JPA/Hibernate · MySQL 8 · WebSocket/STOMP · Spring AI · Razorpay · Leaflet/OpenStreetMap · plain HTML/CSS/JS

> **Status of this build:** it was produced in a sandbox that had **no Maven, no internet and no MySQL**, so the full application
> could **not be compiled or started there**. Read [`docs/TEST_REPORT.md`](docs/TEST_REPORT.md) for exactly what was and was not verified.
> Please run the "First run checklist" below on your PC and report any error text you see.

## 1. Prerequisites (Windows + VS Code)
1. **JDK 17** (Temurin/Oracle/OpenJDK). Check: `java -version` shows 17 (or newer). Set `JAVA_HOME`.
2. **MySQL 8** running on port 3306 (MySQL installer or Docker). Remember the `root` password.
3. **VS Code** + *Extension Pack for Java* + *Spring Boot Extension Pack* (optional but recommended).
4. Maven is **not required**: `mvnw.cmd` uses `mvn` if installed, otherwise downloads Apache Maven 3.9.9 into `%USERPROFILE%\.garagepro\maven` on first use (needs internet once).

## 2. Setup
```text
GaragePro/
  .env.example      <- copy to .env and edit
  backend/          <- Spring Boot app AND the frontend (src/main/resources/static)
  docs/             <- API.md, TEST_REPORT.md, REQUIREMENTS.md
```
1. Copy `.env.example` to `.env` (project root **or** `backend/`) and set at least `DB_PASSWORD`, and ideally `JWT_SECRET` (32+ random characters).
   Alternatively set real environment variables / VS Code launch `env`. `.env` is read automatically by the app.
2. The database is created automatically (`createDatabaseIfNotExist=true`). To create it manually: `CREATE DATABASE garagepro_db CHARACTER SET utf8mb4;`
3. Start the backend, from the `backend` folder:
   ```cmd
   cd backend
   mvnw.cmd spring-boot:run
   ```
   (macOS/Linux: `./mvnw spring-boot:run`). Or open `backend` in VS Code and run `GarageProApplication` from the Spring Boot Dashboard.
4. Open **http://localhost:8081** — the frontend is served by Spring Boot itself, so no Live Server or CORS setup is needed.
   (If you prefer Live Server on port 5500 it still works; the UI then calls `http://localhost:8081`.)

## 3. Default Super Admin
| | |
|---|---|
| Email | `admin@garagepro.com` |
| Password | `Admin@12345` (override with `SUPER_ADMIN_EMAIL` / `SUPER_ADMIN_PASSWORD` **before the first start**) |

Only one Super Admin is seeded. The account is flagged `mustChangePassword`: the API rejects everything except "change password"
until a new password (10+ characters, letters and numbers) is set, and the UI shows the change-password dialog immediately after login.
If you already have an admin row from an older version, the flag is not added automatically — use *Account security* to change the password.

## 4. External services you must configure (all optional except Razorpay if you want payments)
| Feature | Variables | How to get them | Without them |
|---|---|---|---|
| **Spring AI assistant** | `OPENAI_API_KEY`, optional `AI_MODEL` | https://platform.openai.com/api-keys → *Create new secret key* (billing must be enabled). Put it in `.env`. | Assistant answers with built-in checklists and says AI is not configured. Provider errors / rate limits also fall back gracefully. |
| **Razorpay (test mode)** | `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET` | https://dashboard.razorpay.com → switch to **Test Mode** → *Account & Settings → API Keys → Generate Test Key* (`rzp_test_…`). | Payments are refused with "gateway not configured". There is **no fake payment mode**. Test cards: https://razorpay.com/docs/payments/payments/test-card-details/ |
| **Cloudinary images** | `CLOUDINARY_CLOUD_NAME`, `CLOUDINARY_API_KEY`, `CLOUDINARY_API_SECRET` | https://console.cloudinary.com → *Dashboard → API Keys*. | Images are validated and stored on local disk under `backend/uploads` and served at `/uploads/...`. |
| Maps | none | OpenStreetMap tiles + Leaflet from CDN (internet needed in the browser). | Map area shows a notice; lists still work. |
| Browser push | not implemented | In-app real-time notifications use WebSocket/STOMP (see below). OS-level web-push would require VAPID keys + a service worker and is **not** included. | — |

## 5. How the main workflow works
1. **Garage owner** registers (garage starts `PENDING`) → **Super Admin** logs in → *Garage approvals* → Approve. Only `APPROVED` garages from active owners appear in searches.
2. Owner adds mechanics (*Mechanics*). **Customer** registers, shares GPS (or types coordinates), searches nearby garages, submits a request (with optional photo).
3. Owner is notified live → Accept → *Assign mechanic* (only free, active mechanics; a mechanic cannot be on two active jobs).
4. Assigning creates a **private job link** (`/mechanic.html?token=…`). Copy it from the request row and send it to the mechanic (SMS/WhatsApp).
   The mechanic opens it on their phone, sees the job, taps *On the way → Arrived → In progress → Completed*, and can **share live GPS**.
   (The owner can do the same from the dashboard, including sharing the owner's device GPS.)
5. Customer sees the status timeline and the mechanic on a map (STOMP push + 10 s polling fallback) while live tracking is enabled in *Platform settings*.
6. After `COMPLETED` the customer pays through Razorpay Checkout; the **server** creates the order, takes the amount from the booking, and marks it paid only after verifying Razorpay's HMAC signature. Receipts are available in *Payments & receipts*.
7. Customer leaves a review (and can file a complaint, visible to the Super Admin).

Status flow: `REQUESTED → ACCEPTED → MECHANIC_ASSIGNED → ON_THE_WAY → ARRIVED → IN_PROGRESS → COMPLETED`, plus `REJECTED` (owner, from REQUESTED) and `CANCELLED` (customer, until the mechanic is on the way). Anything else is rejected with HTTP 409.

## 6. First run checklist (please do these once)
1. `cd backend` → `mvnw.cmd -q test` — runs the unit tests (state machine, geo, payment signature, image validation…).
2. `mvnw.cmd spring-boot:run` — look for `Started GarageProApplication`; tables are created automatically.
3. Open http://localhost:8081 → log in as Super Admin → change password.
4. Register a garage owner and a customer (two browsers / private window), approve the garage, run the workflow in section 5.
5. Add Razorpay test keys and pay a completed booking with a Razorpay test card.

## 7. Security notes
* BCrypt passwords, stateless JWT (12 h by default), role-based URL rules **plus** ownership checks in services; entities are never returned directly (no password hashes / other users' data).
* Brute-force protection on login (5 failures / 10 min per e-mail), AI request rate limit, image upload validation by real file header + size + per-role categories, only upload-endpoint URLs accepted as image URLs.
* WebSocket CONNECT requires the JWT; users can subscribe only to their own `/user/queue/**`.
* Production checklist: HTTPS, strong `JWT_SECRET`, change the admin password, set `DDL_AUTO=validate` after the first run and manage schema with Flyway/Liquibase, restrict `FRONTEND_ORIGINS`, back up MySQL, store uploads on Cloudinary/S3.
* Known limits: tokens stay valid until expiry after a password change; in-memory rate limiters are per server instance; the mechanic job link is a bearer secret (anyone with it can update that job until it is completed).
