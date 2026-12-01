# GaragePro — test report (honest status)

Environment where this build was produced: Linux sandbox with **JDK 21 runtime + javac module, Node 22, Python**, but **no Maven, no internet (so no Spring/Hibernate/MySQL jars), no MySQL server**.
Consequence: the Spring application itself was **never compiled with its dependencies, never started and never connected to MySQL here**.
Nothing below marked NOT VERIFIED should be assumed to work until you run it. Section 6 of the README lists the commands.

## A. Executed and PASSED
| # | What | How | Result |
|---|---|---|---|
| 1 | Booking state machine: full happy path, 7 invalid transitions (skip steps, reopen terminal states, same-state), cancellation rules | `DomainLogicTest` compiled with `javac` and run with a minimal assertion shim (same test class that `mvn test` runs with JUnit 5) | PASS |
| 2 | Haversine distance (0 km, Delhi–Mumbai ≈ 1150 km) and coordinate range checks | same | PASS |
| 3 | Razorpay signature: valid accepted; wrong payment id, fake `test_sig_*` value and wrong secret rejected | same | PASS |
| 4 | Image validation by file header (PNG/JPEG accepted, HTML/script text rejected) | same | PASS |
| 5 | Password policy and sliding-window rate limiter | same | PASS |
| 6 | Frontend JavaScript syntax (`app.js`, `mechanic.js`) | `node --check` | PASS |
| 7 | Java **syntax** of all 65 main source files and internal cross-references between project classes | `javac` run over all sources: **0 syntax errors; every remaining error is a missing third-party jar** (Spring, Jakarta, Jackson, JJWT…). No unresolved project-internal symbol was reported | PASS (partial — see B) |
| 8 | `pom.xml` is well-formed XML | parser | PASS |

## B. NOT VERIFIED (needs your machine)
* Full compilation against Spring Boot 3.4.5 / Spring AI 1.0.0 (type-level errors hidden behind missing jars could still exist, e.g. an API signature I used from memory).
* Application start-up, Hibernate schema creation on MySQL 8, `.env` import (`spring.config.import`), the `EnvironmentPostProcessor` that keeps Spring AI bootable without a key.
* Every REST endpoint, role-based rules, approval workflow, booking workflow, mechanic assignment (incl. concurrent assignment), status transitions through HTTP, notifications over STOMP, live tracking, mechanic job page.
* Browser UI behaviour (the old UI could not load at all because of a JS syntax error; the new one passes the syntax check only).
* **Spring AI** answers (needs `OPENAI_API_KEY`) — NOT VERIFIED.
* **Razorpay** order creation / checkout / signature verification against Razorpay (needs test keys) — only the signature maths is verified (A3) — NOT VERIFIED end-to-end.
* **Cloudinary** upload (needs credentials) — NOT VERIFIED. Local-disk upload path — NOT VERIFIED at runtime.

## C. Defects found in the uploaded project and fixed
| Severity | Problem found | Fix |
|---|---|---|
| Blocker | `app.js` had an unterminated string (line 983) → **the whole UI failed to load** | Frontend rewritten; syntax-checked |
| Blocker | Maven "wrapper" was a stub that only called an installed `mvn` and had no wrapper properties | Real bootstrap scripts that download Maven if absent |
| Blocker | `.env.example` was never read by Spring Boot (README claimed it was); empty `OPENAI_API_KEY=` would crash Spring AI at start-up | `.env` imported via `spring.config.import`; blank AI key guarded by a post-processor |
| Critical | **Payment bypass:** with no Razorpay keys any `test_sig_…` string marked a payment PAID; the browser chose the amount; payment allowed before service completion; success could be forged by the manual "paste signature" prompt | Server-side amount, no mock mode, signature-only success, COMPLETED-only, row locks, idempotent verify, real Razorpay Checkout |
| Critical | API returned raw entities: customers received garage-owner e-mail/phone, public reviews exposed reviewers' bookings and contact data, owners received customer e-mail, payments exposed nested users | `ViewMapper` DTO layer, audience-specific fields |
| Critical | WebSocket topics were public: anyone could subscribe to `/topic/notifications/{id}` of any user | JWT-checked CONNECT, per-user queues, publishing blocked |
| High | Owner status endpoint could jump to MECHANIC_ASSIGNED/COMPLETED without a mechanic; ON_THE_WAY→IN_PROGRESS skipped ARRIVED; same-state "transitions" re-sent notifications | Strict state machine + dedicated endpoints |
| High | Mechanic could be assigned to several simultaneous jobs; no locking; deactivation while on a job | Busy check, pessimistic locks, `@Version` |
| High | Hard-coded JWT secret and admin password defaults; no forced password change | Random per-run secret if unset; `mustChangePassword` enforced server-side and in UI |
| High | Generic exception handler returned internal messages as 400; unauthenticated requests returned 403 | Consistent JSON errors, 500 without leaks, 401 entry point |
| Medium | Image upload trusted client content-type/extension; any user could upload to any folder; arbitrary URLs (`javascript:`) accepted for images | Header sniffing, per-role categories, trusted-URL check; Cloudinary implemented (was a label only) |
| Medium | "Live GPS" was a `prompt()` asking a human to type coordinates | Real `watchPosition` sharing from mechanic link / owner device + STOMP push + polling fallback |
| Medium | Missing features: mechanic receives assignment, customer tracking endpoint, complaints, receipts, review/cancel dialogs, forced default coords (Faridabad) in forms, owner reviews scope | Added |
| Low | Registration not transactional (owner could exist without garage); no phone/range validation; no login throttling; AI had no limits | Fixed |
