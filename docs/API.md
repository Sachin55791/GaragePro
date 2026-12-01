# GaragePro REST API & WebSocket reference

Base URL `http://localhost:8081/api` · JSON in/out · `Authorization: Bearer <JWT>` unless marked **public**.
Errors always look like `{"error":"message","status":409,"timestamp":"…"}`.
Codes: 400 validation · 401 not logged in / bad login · 403 wrong role, deactivated, or password change required (`"code":"PASSWORD_CHANGE_REQUIRED"`) · 404 not found *or not yours* · 409 invalid state (e.g. bad status transition, duplicate) · 429 rate limited.

## Auth (public)
| Method & path | Body | Notes |
|---|---|---|
| POST `/auth/register/customer` | name, email, phone, password | password: 8+ chars, letter + number |
| POST `/auth/register/owner` | name, email, phone, password, garageName, address, latitude, longitude, [city, state, workingHours, services, description] | creates owner + garage `PENDING` |
| POST `/auth/login` | email, password | returns `token, id, name, email, phone, role, mustChangePassword`; 5 failures/10 min per e-mail → 429 |

## Any logged-in user
| Method & path | Notes |
|---|---|
| GET `/me` · PUT `/me` | profile (+ platform settings) · update name/phone |
| POST `/me/password` | `currentPassword,newPassword` (Super Admin: 10+ chars) |
| POST `/uploads/image` | multipart `file` (≤5 MB, real JPEG/PNG/WEBP/GIF) + `category`: `garages`,`workshops`,`mechanics` (owner) · `vehicles`,`breakdowns` (customer). Returns `{url, storageMode}` |
| GET `/notifications` · GET `/notifications/unread-count` · PUT `/notifications/{id}/read` · PUT `/notifications/read-all` | own notifications only |
| GET `/garages/nearby?lat&lng&radiusKm` | approved garages of active owners, sorted by Haversine distance |
| GET `/garages/{id}` | approved garage details + reviews (no owner PII) |
| POST `/ai/assistant` | `{message}` (≤1000 chars, rate limited) → `{reply, aiConfigured, source: ai|fallback|none}` |

## Customer — role `CUSTOMER`
| Method & path | Notes |
|---|---|
| GET/POST `/customer/vehicles` · DELETE `/customer/vehicles/{id}` | saved vehicles |
| POST `/customer/bookings` | garageId, serviceType (`ROADSIDE_ASSISTANCE`/`GARAGE_APPOINTMENT`), problemDescription, customerAddress, latitude, longitude (required for roadside), [requestedService, vehicleId or vehicleType/vehicleMake/vehicleModel/registrationNumber, photoUrl]. Price is set by the server, never by the client. Max 5 active requests |
| GET `/customer/bookings` | own bookings |
| GET `/customer/bookings/{id}/tracking` | status + mechanic position (only while live tracking is on) |
| POST `/customer/bookings/{id}/cancel` | allowed in REQUESTED / ACCEPTED / MECHANIC_ASSIGNED |
| POST `/customer/bookings/{id}/review` | rating 1-5, comment; only after COMPLETED, once |
| GET/POST `/customer/complaints` | complaint about a booking |
| GET `/payments/config` · POST `/payments/order` `{bookingId}` · POST `/payments/verify` · GET `/payments/history` · GET `/payments/{id}/receipt` | see "Payments" |

## Garage owner — role `SHOP_OWNER`
| Method & path | Notes |
|---|---|
| GET/PUT `/owner/garage` | own garage incl. approval status & admin note |
| GET `/owner/bookings` | requests for own garage (customer phone + location visible) |
| PUT `/owner/bookings/{id}/decision` | `{accepted:true|false, reason}` only from REQUESTED |
| POST `/owner/bookings/{id}/assign-mechanic` | `{mechanicId}` only from ACCEPTED; mechanic must be active, own, and not on another active job; creates the private mechanic link token |
| PUT `/owner/bookings/{id}/status` | `{status: ON_THE_WAY|ARRIVED|IN_PROGRESS|COMPLETED, ownerNote, estimatedArrival, finalPrice}` — strict order enforced |
| PUT `/owner/bookings/{id}/price` | `{finalPrice}` in IN_PROGRESS/COMPLETED while unpaid |
| GET/POST `/owner/mechanics` · PUT/DELETE `/owner/mechanics/{id}` | CRUD (delete = deactivate if the mechanic has history; refused while on a job) |
| PUT `/owner/mechanics/{id}/location?bookingId=` | `{latitude,longitude}` live position |
| GET `/owner/earnings` · GET `/owner/reviews` | paid totals / reviews of own garage |

## Mechanic job link — public, token is the credential
| Method & path | Notes |
|---|---|
| GET `/mechanic-link/{token}` | job details (customer name/phone/location/problem) or `{closed:true}` after the job ends |
| POST `/mechanic-link/{token}/status` | `{status}` one of ON_THE_WAY, ARRIVED, IN_PROGRESS, COMPLETED (order enforced) |
| POST `/mechanic-link/{token}/location` | `{latitude,longitude}`; 60 calls/min per token |

## Super Admin — role `SUPER_ADMIN`
| Method & path | Notes |
|---|---|
| GET `/admin/dashboard` | counts of customers, owners, garages, mechanics, bookings, … |
| GET `/admin/garages[?status=PENDING]` · PUT `/admin/garages/{id}/decision` `{approved,reason}` | approval workflow (only place garages become APPROVED) |
| GET `/admin/users[?role=]` · PUT `/admin/users/{id}/status` `{active}` | activate/deactivate (not the Super Admin) |
| GET `/admin/bookings` · GET `/admin/reviews` | all requests / reviews |
| GET `/admin/complaints` · PUT `/admin/complaints/{id}/resolve` `{response}` | complaints |
| GET/PUT `/admin/settings` | searchRadius, service fee, paymentsEnabled, liveTrackingEnabled, banner |

## Payments (Razorpay)
1. `POST /payments/order {bookingId}` — booking must be COMPLETED and unpaid; amount = `finalPrice` or the quoted fee (server side). Creates a Razorpay order through the REST API.
2. Browser opens Razorpay Checkout with `razorpayKeyId`, `orderId`, `amountPaise`.
3. `POST /payments/verify {razorpayOrderId, razorpayPaymentId, razorpaySignature}` — server recomputes `HMAC_SHA256(orderId|paymentId, secret)`; only a valid signature sets `PAID`. Repeating the call is idempotent; a second payment for a paid booking is refused. `{failed:true}` can only mark an unpaid order `FAILED`.

## WebSocket / STOMP
Endpoint `/ws` (SockJS). Send header `Authorization: Bearer <JWT>` in the STOMP `CONNECT` frame. Subscribe (own queues only):
* `/user/queue/notifications` — `{id,title,message,createdAt}`
* `/user/queue/booking` — `{bookingId,status}` (refresh trigger)
* `/user/queue/tracking` — `{bookingId,status,latitude,longitude,updatedAt}`
Clients cannot publish.
