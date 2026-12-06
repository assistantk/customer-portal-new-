# CRIS Freight Code Generator (Customer Portal)

A web portal for Indian Railways freight customers/officials to register, search, verify and request changes to FOIS master codes (Global Customer Code, Handling Agent Code, Ownership Code, GSTIN). It is built and deployed as **two independent WebLogic applications**:

| Application | WAR | Context root | Purpose |
|---|---|---|---|
| Angular frontend | `FreightCodeWeb.war` | `/FreightCodeWeb` | Static production web app (UI) |
| Spring Boot backend | `FreightCodeApi.war` | `/FreightCodeApi` | Authentication, customer APIs, DB-backed services |

Same-origin URLs once deployed:

- Frontend: `http://host:port/FreightCodeWeb/`
- Backend: `http://host:port/FreightCodeApi/`
- API base used by the frontend in production: `/FreightCodeApi/api`

---

## Table of Contents

1. [Features](#1-features)
2. [Technology Stack](#2-technology-stack)
3. [Project Structure](#3-project-structure)
4. [Software Requirements Specification (SRS)](#4-software-requirements-specification-srs)
5. [Prerequisites](#5-prerequisites)
6. [Configuration](#6-configuration)
7. [Run Locally](#7-run-locally)
8. [Build WAR Files](#8-build-war-files)
9. [Deploy on WebLogic](#9-deploy-on-weblogic)
10. [How to Use the Application](#10-how-to-use-the-application)
11. [API Reference](#11-api-reference)
12. [Authentication & Security](#12-authentication--security)
13. [Logging](#13-logging)
14. [Smoke Tests](#14-smoke-tests)
15. [Troubleshooting](#15-troubleshooting)

---

## 1. Features

- **Login with RMS authentication**: User ID + password + division code + CAPTCHA, then designation selection and OTP verification.
- **Role-based access**: every valid RMS role can open Home; **Code Generation** and **Verification** need the `SR-DCM` designation.
- **Registration / update forms** for Global Customer, Handling Agent and Ownership codes (city optional).
- **Verification screen**: search by Global Customer Code, GSTIN, Handling Agent Code or Ownership Code.
- **DBA request emails**: INSERT / UPDATE / DELETE SQL is emailed to the DBA, who reviews and executes it manually. The application never executes these statements itself.
- **Admin Delete Request page**: Global Code and Handling Agent Code only, with company-name confirmation before emailing.
- **Browser-side OCR** (PAN and documents) using `tesseract.js` and `pdfjs-dist`.
- **Session security**: server-side sessions, 4-hour inactivity timeout, cross-tab logout, HTTPS enforcement for credentials.
- **Production-grade logging** with request IDs and sensitive-data masking.

## 2. Technology Stack

| Layer | Technology |
|---|---|
| Frontend | Angular 22, TypeScript, RxJS, CSS (hash routing) |
| OCR | `pdfjs-dist`, `tesseract.js` (runs in browser) |
| Backend | Spring Boot 2.7.12 (Spring Framework 5.3), Java 8-compatible source, `javax.servlet` |
| Database | Oracle via JDBC/JPA (users looked up in `TMS3T.AEM_USER`) |
| External services | RMS REST endpoints (credential validation, OTP), SMTP (DBA emails) |
| Build tools | npm + Angular CLI, Maven Wrapper (`mvnw` / `mvnw.cmd`), PowerShell script `build-war.ps1` |
| Logging | SLF4J + Logback, AOP monitoring, MDC request tracing |
| App server | Oracle WebLogic (two separate WAR deployments) |

## 3. Project Structure

```
customer-portal-new-/
├── angular-frontend/
│   ├── deployment/WEB-INF/            # Frontend WAR descriptors (weblogic.xml)
│   ├── public/assets/                 # Logos, background, OCR assets
│   ├── src/app/                       # Pages, layout, services, auth guards
│   ├── src/environments/              # Dev and production API base URLs
│   └── src/proxy.conf.json            # Local Angular -> Spring proxy
├── src/main/java/com/cris/customerportal/
│   ├── config/                        # CORS, authentication interceptor
│   ├── controller/                    # Auth and customer REST controllers
│   ├── repository/                    # Oracle/JDBC repositories
│   └── service/                       # Authentication and business services
├── src/main/webapp/WEB-INF/weblogic.xml   # Backend context root
├── pom.xml                            # Backend WAR build
├── build-war.ps1                      # Builds BOTH WARs
├── .env.example                       # Template for environment variables
└── dist/deployment/                   # Output: final frontend + backend WARs
```

## 4. Software Requirements Specification (SRS)

### 4.1 Purpose and scope
The portal lets authorised railway users generate, verify and request changes to FOIS freight master codes while keeping all database changes under DBA control.

### 4.2 Users
| User | Access |
|---|---|
| Any valid RMS user | Login, Home |
| `SR-DCM` designation | Code Generation, Verification |
| Admin | Delete Request page |
| DBA (email recipient) | Reviews and executes emailed SQL |

### 4.3 Functional requirements
| ID | Requirement |
|---|---|
| FR-1 | The system shall serve a server-validated, single-use CAPTCHA before authentication. |
| FR-2 | The system shall validate credentials against RMS (`ATVLDTUSER`) and list the designations returned. |
| FR-3 | The user shall select a designation and verify an OTP (generated, delivered and verified by RMS) before a session is created. |
| FR-4 | OTP resend shall be limited by a 1-minute cooldown per user (HTTP 429 with `retryAfterSeconds`). |
| FR-5 | The system shall restrict Code Generation and Verification to `SR-DCM`, enforced by Angular route guards and the backend session interceptor. |
| FR-6 | The system shall support searching Global Customer, GSTIN, Handling Agent and Ownership records. |
| FR-7 | The system shall generate INSERT/UPDATE requests and email them to the DBA. For updates, only changed fields are included; no-change requests are rejected (`No changes detected for this record.`). |
| FR-8 | Ownership registration shall check ownership tables independently and permit INSERT only when the code exists in the global-customer table. |
| FR-9 | The admin shall be able to request DELETE for Global Code / Handling Agent Code after confirming the verified company name. |
| FR-10 | The system shall extract data from uploaded documents using in-browser OCR. |
| FR-11 | The system shall provide logout, session check and cross-tab logout. |

### 4.4 Non-functional requirements
| Area | Requirement |
|---|---|
| Security | TLS for browser-to-backend; credential submission rejected over non-HTTPS unless explicitly overridden for internal test; passwords never stored in the browser; logs mask credentials and PII. |
| Session | 4 hours inactivity (authenticated), 30 minutes (pre-auth). |
| Compatibility | Servlet 3.1-compatible container (`javax.*`); Jakarta-only containers are not supported. |
| Maintainability | Two independently deployable WARs; environment-based configuration. |
| Observability | Request-ID tracing via `X-Request-Id`; console logging captured by WebLogic. |
| Network | Backend must reach Oracle, RMS and SMTP; RMS traffic is plain HTTP and must stay on the trusted CRIS network. |

### 4.5 Hardware / software requirements
| Item | Requirement |
|---|---|
| Developer machine | Windows with PowerShell (build script is `.ps1`), 8 GB RAM recommended |
| JDK | Java 8 or later, compatible with Maven and the target WebLogic |
| Node.js / npm | Version supported by `angular-frontend/package.json` |
| Server | Oracle WebLogic (version to be confirmed with the server administrator) |
| Database | Oracle |
| Linux server extras | `-Djava.awt.headless=true`, `fontconfig` and a font package (e.g. `fonts-dejavu-core` / `dejavu-sans-fonts`) for CAPTCHA rendering |
| Browser | Modern evergreen browser (Chrome, Edge, Firefox) |

### 4.6 External interfaces
- **RMS**: `ATVLDTUSER` (credential validation), `RTGNRTOTP` (OTP generate/resend), `RTVRFYOTP` (OTP verify).
- **Oracle DB**: `TMS3T.AEM_USER`, `MEMGLBLCUST`, `MEMGLBLHNDGAGNT`, `MEMWGONOWNRSHIP`.
- **SMTP**: DBA request emails.

## 5. Prerequisites

Install:

1. JDK 8+ and set `JAVA_HOME`
2. Node.js + npm
3. Git
4. Network access to Oracle, RMS and SMTP (needed for backend features)

Maven does not need installing; use the bundled wrapper (`mvnw.cmd`).

```powershell
git clone https://github.com/assistantk/customer-portal-new-.git
cd customer-portal-new-
```

## 6. Configuration

### 6.1 Environment variables
Copy `.env.example` and fill in approved values. **Never commit real credentials.**

| Variable | Purpose |
|---|---|
| Oracle and SMTP variables | See `.env.example` for the full list |
| `RMS_API_BASE_URL` | RMS base for credential validation (backend appends `/ATVLDTUSER`) |
| `RMS_OTP_API_BASE_URL` | RMS base for OTP (appends `/RTGNRTOTP`, `/RTVRFYOTP`) |
| `REQUIRE_HTTPS` | `true` (default). Set `false` only for local HTTP dev or an isolated internal HTTP test host |
| `TRUSTED_HTTPS_PROXY_ADDRESSES` | Comma-separated proxy IPs allowed to send `X-Forwarded-Proto: https` |

### 6.2 Dev (test) server vs Online (production) server

The **only** change needed between a dev/test WAR and an online WAR is the **RMF user value** in `application.properties`. The online login API and the dev login API are different, so this value points to a different API in each environment.

Open `application.properties`, find the RMF user setting, and change it manually as described in the comments written in that file:

| Target | RMF user value in `application.properties` |
|---|---|
| Dev / Test server | Use the **dev** RMF user value (dev login API) |
| Online / Production server | Use the **online** RMF user value (online login API) |

> No other property or `pom.xml` change is required to switch between dev and online. Always rebuild the WAR after changing the value.

## 7. Run Locally

### Step 1: Start the backend (Spring Boot)

From the repository root in PowerShell:

```powershell
[Console]::InputEncoding  = [System.Text.UTF8Encoding]::new()
[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new()
chcp 65001
.\mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=dev
```

Backend listens on `http://localhost:8080`. For plain-HTTP local development only, set `REQUIRE_HTTPS=false`.

### Step 2: Start the frontend (Angular)

In a second terminal:

```powershell
Set-Location .\angular-frontend
npm ci
npm start
```

Open `http://localhost:4200`. The dev environment calls `/api`, and `src/proxy.conf.json` forwards it to `http://localhost:8080`.

### Step 3: Verify

```powershell
curl.exe -i "http://localhost:8080/api/auth/session"
```

Expected without a session: `401` with JSON.

## 8. Build WAR Files

### 8.1 Build both WARs (recommended)

```powershell
.\build-war.ps1
```

The script runs `npm ci`, builds Angular (`production` by default), packages and validates the frontend WAR, runs Maven package and tests, verifies the backend WAR, and copies the outputs to:

```
dist/deployment/FreightCodeWeb.war    # frontend
dist/deployment/FreightCodeApi.war    # backend  (also at target/FreightCodeApi.war)
```

It exits non-zero if any build or validation step fails.

### 8.2 WAR for the ONLINE (production) server

1. In `application.properties`, set the **online** RMF user value (see [section 6.2](#62-dev-test-server-vs-online-production-server)).
2. Build with the default production configuration (HTTPS enforced):

```powershell
.\build-war.ps1
```

3. Keep `REQUIRE_HTTPS=true` on the server. Behind a TLS-terminating proxy or load balancer, also set `TRUSTED_HTTPS_PROXY_ADDRESSES`.

### 8.3 WAR for the DEV / TEST server

1. In `application.properties`, set the **dev** RMF user value (see [section 6.2](#62-dev-test-server-vs-online-production-server)).
2. Build the WARs:

```powershell
.\build-war.ps1
```

3. If the dev server is internal and HTTP-only (no TLS), build with the `internal-http` Angular configuration instead and set `REQUIRE_HTTPS=false` on that server:

```powershell
.\build-war.ps1 -AngularConfiguration internal-http
```

> Never use `internal-http` / `REQUIRE_HTTPS=false` for internet-facing deployments.

### 8.4 Manual build (without the script)

```powershell
Set-Location .\angular-frontend
npm ci
npm run build -- --configuration production
Set-Location ..
.\mvnw.cmd clean package
```

This builds only the Angular bundle and the backend WAR. It does **not** produce the frontend WAR; use `build-war.ps1` for that.

## 9. Deploy on WebLogic

Deploy the two WARs independently to the same Managed Server or cluster:

1. Deploy `dist/deployment/FreightCodeApi.war` and confirm context root `/FreightCodeApi`.
2. Deploy `dist/deployment/FreightCodeWeb.war` and confirm context root `/FreightCodeWeb`.
3. Set the Oracle and SMTP environment variables for the backend deployment/server.
4. Confirm both deployments are **Active** and served from the same origin.

Notes:
- Do not set `server.servlet.context-path` in Spring; the backend context is set in `src/main/webapp/WEB-INF/weblogic.xml`.
- Angular uses hash URLs (e.g. `/FreightCodeWeb/#/login`), so no SPA rewrite rules are needed.
- The frontend WAR maps `.wasm`, `.mjs`, `.traineddata`, `.webp` content types for OCR and images. If OCR fails after deployment, check that `/FreightCodeWeb/assets/...` files return successfully.
- Recommended: configure `Cache-Control: public, max-age=86400` for `/FreightCodeWeb/assets/*.webp` (not `immutable`).
- WebLogic JVM options (as needed): `-Dfile.encoding=UTF-8`, `-Duser.timezone=Asia/Kolkata`; on Linux add `-Djava.awt.headless=true`.
- Session cookie: use HTTPS, `HttpOnly`, `Secure`, `SameSite=Lax`, scoped to `/FreightCodeApi`.

## 10. How to Use the Application

1. Open `http://host:port/FreightCodeWeb/` (or `http://localhost:4200` locally).
2. **Login**: enter User ID, password and division code, then solve the CAPTCHA.
3. **Select designation** from the list returned by RMS.
4. **Enter the OTP** delivered by RMS. Use *Resend* after the 1-minute cooldown if needed.
5. You land on **Home**. Available menus depend on your designation:
   - **Code Generation / Registration** (`SR-DCM`): register or update Global Customer, Handling Agent or Ownership codes. Upload documents (PAN etc.) to auto-fill via OCR. Submitting emails the SQL request to the DBA.
   - **Verification** (`SR-DCM`): search by Global Customer Code, GSTIN, Handling Agent Code or Ownership Code.
   - **Delete Request** (admin): choose Global Code or Handling Agent Code, verify and confirm the company name, then submit to the DBA.
6. **Logout** from the menu. Sessions also end after 4 hours of inactivity, and logging out in one tab logs out the others.

## 11. API Reference

All auth routes are under `/api/auth` (locally `http://localhost:8080`, deployed `/FreightCodeApi/api/auth`).

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/auth/captcha` | Session-bound CAPTCHA image |
| POST | `/api/auth/validate-user` | Validate `userId`, `password`, `divisionCode`, `captchaInput` against RMS |
| POST | `/api/auth/select-designation` | Confirm designation and request initial OTP |
| POST | `/api/auth/resend-otp` | Resend OTP after cooldown |
| POST | `/api/auth/verify-otp` | Verify OTP and create the authenticated session |
| POST | `/api/auth/login` | Legacy login `{"userId","password","captchaInput"}` |
| GET | `/api/auth/session` | Check session (`/api/auth/me` is an alias) |
| POST | `/api/auth/logout` | Invalidate the current session |

All `/api/customers/**` endpoints require an authenticated session. `/api/auth/register` is not implemented in the backend; the signup form exists only in the frontend.

## 12. Authentication & Security

- TLS is required between browser and backend in production. Angular refuses to send credentials unless the page and API URL are HTTPS (except the `internal-http` build).
- Backend-to-RMS traffic uses plain HTTP; restrict it to the trusted CRIS network.
- CAPTCHA answers are single-use and validated before RMS or database lookup.
- OTPs are created, stored, delivered and expired by RMS; the portal never generates or stores them.
- Legacy login accepts `AAVUSERID` or `AAVEMAILID` (case-insensitive) from `TMS3T.AEM_USER`. The account must satisfy: `AACUSERDELTFLAG='N'`, `AADRTRMNTDATE > SYSDATE`, `AADPSWDXPRYTIME > SYSDATE`, `AACEDSPFLAG='E'`. The password hash is computed by Oracle, not Java.
- Never commit `.env` or real credentials. Keep `.env` in `.gitignore` and use `.env.example` as the template.

## 13. Logging

SLF4J + Logback, console output (captured by WebLogic's server log or `docker logs`).

| Profile | App log level | Notes |
|---|---|---|
| `dev` | `DEBUG` | Hibernate SQL shapes and Spring MVC debug; bind values never logged |
| `prod` | `INFO` | Web/security noise at `WARN` |

- Passwords, OTPs, tokens, cookies, session IDs and Authorization values are masked. PAN, GSTIN, Aadhaar, mobile numbers and emails are masked or redacted.
- Every request gets a safe `X-Request-Id` (MDC `requestId`) echoed in the response header.

## 14. Smoke Tests

```powershell
# Session check (expect 401 + JSON when not logged in)
curl.exe -i "http://host:port/FreightCodeApi/api/auth/session"

# CAPTCHA (expect JSON with an image data URI and a session cookie)
curl.exe -i -c .\session-cookies.txt "http://host:port/FreightCodeApi/api/auth/captcha"
```

Delete `session-cookies.txt` after testing and never share it.

## 15. Troubleshooting

| Problem | Fix |
|---|---|
| WebLogic HTML `404` on `/FreightCodeApi/...` | Backend WAR not active, wrong context root, or routed to the wrong Managed Server |
| CAPTCHA returns `503` | Add `-Djava.awt.headless=true`, install `fontconfig` and a DejaVu font package, check the startup self-check log |
| Login blocked on HTTP | Expected. Use HTTPS, or the `internal-http` build with `REQUIRE_HTTPS=false` for isolated internal hosts only |
| `429` on OTP resend | Wait for `retryAfterSeconds` (1-minute cooldown) |
| OCR not working after deployment | Verify `.wasm`, `.mjs`, `.traineddata` assets under `/FreightCodeWeb/assets/` return correct content types |
| Garbled log characters | Run `chcp 65001`, set UTF-8 console encoding, and add `-Dfile.encoding=UTF-8` on the server |
| Works locally, fails on server (or reverse) | Re-check the RMF user value in `application.properties` ([section 6.2](#62-dev-test-server-vs-online-production-server)) and rebuild the WAR |
| Jakarta/`javax` errors | Spring Boot 2.7 needs a Servlet 3.1 (`javax.servlet`) container; Jakarta-only containers are unsupported |

---

*Internal CRIS / Indian Railways project. Do not commit credentials or share internal endpoints publicly.*
