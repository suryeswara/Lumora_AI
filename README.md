# AI-Powered E-Commerce Platform

A full-stack e-commerce application (Spring Boot + React) with **JWT security**, **concurrency-safe ordering**, and a **RAG layer** (Spring AI + pgvector) that powers semantic product search, a customer-support chatbot, and AI-assisted product creation.

## Highlights

- **Concurrency-safe checkout**: orders run in one transaction with pessimistic row locks (`SELECT … FOR UPDATE`) taken in a fixed order, so two buyers can't oversell the last unit and can't deadlock each other.
- **Tenant-safe RAG**: the chatbot's vector query is filtered *before* the LLM sees anything (`type = product OR (type = order AND ownerEmail = caller)`), so one customer can never retrieve another's orders.
- **Eventually-consistent vector index**: embeddings are updated by an after-commit event listener, so a rolled-back order never reaches the index and no DB transaction stays open during slow OpenAI calls.
- **Stateless auth**: Spring Security + JWT (HS256), BCrypt password hashing, `USER` / `ADMIN` roles, centralised CORS allow-list.
- **Order lifecycle**: `PLACED → CONFIRMED → SHIPPED → DELIVERED`, with cancellation (stock restored) before shipping. Illegal jumps are rejected by a small state machine.
- **Customer profile and checkout autofill**: each account saves a phone number and delivery address; checkout fills them in, and every order keeps its own copy of the address.
- **Dummy payment gateway**: card and UPI payments behind a `PaymentGateway` interface, with test cards, idempotency keys so a retry never charges twice, refunds when a paid order is cancelled, and automatic cancellation of orders that are not paid in 15 minutes.
- **Delivery dates by pincode**: the admin sends each customer an expected delivery date, with a suggestion estimated from the dispatch and destination pincodes.
- **A designed, accessible interface**: a Tailwind design system (self hosted Geist font, Phosphor icons, named text styles, spacing and radius tokens), light and dark themes, a floating glass navigation, scroll reveals that respect reduced motion, skeleton loading, accessible dialogs, and a design rule checker that runs in CI.
- **Production hygiene**: bean validation, uniform JSON errors, OpenAPI/Swagger docs, Dockerfiles, one-command `docker compose`, CI workflow, Testcontainers integration tests.

## Features

| Area | What it does |
|---|---|
| Storefront | Browse products, product detail, cart, checkout (login required to order) |
| Accounts | Register / login, role-based UI and API access |
| Orders | Place order, "My orders", pay, cancel (a paid order is refunded), admin status updates and a full order view |
| Profile | Save phone and delivery address once; checkout is filled in automatically |
| Payments | Pay by card or UPI through a dummy gateway in test mode; unpaid orders are cancelled after 15 minutes and the stock is released |
| Delivery dates | Admin sees the destination and a pincode based suggestion, then sends the expected delivery date to the customer |
| AI semantic search | Natural-language product search: vector retrieval, then LLM re-ranking, then real entities loaded from the DB |
| AI support chatbot | RAG over products and the caller's own orders |
| AI product creation (admin) | Generate a description, an image, or a whole product draft from one sentence; the form is pre-filled for review, nothing is saved automatically |
| Admin | Catalog CRUD, order management, vector re-index |

## Architecture

### High-level system

```mermaid
flowchart LR
    Browser["React 18 + Vite SPA<br/>(nginx in Docker)"]
    subgraph API["Spring Boot 3.5 · Java 21"]
        Sec["Spring Security<br/>JwtAuthFilter · role rules · CORS"]
        Ctl["Controllers<br/>Auth · Product · Order · Chat · Admin"]
        Svc["Services<br/>Order · Product · ChatBot · ProductGeneration"]
        Idx["Vector sync<br/>after-commit listener"]
    end
    subgraph PG["PostgreSQL 16 + pgvector"]
        Rel[("Relational tables<br/>app_user · product · orders · order_item")]
        Vec[("vector_store<br/>embeddings + metadata")]
    end
    OpenAI["OpenAI API<br/>gpt-4o · text-embedding-3-small · gpt-image-1"]

    Browser -->|"JSON + Bearer JWT"| Sec --> Ctl --> Svc
    Svc -->|"JPA + row locks"| Rel
    Svc -->|"publish event"| Idx
    Idx -->|"after COMMIT"| Vec
    Idx -->|"embeddings"| OpenAI
    Svc -->|"chat / images"| OpenAI
    Svc -->|"filtered similarity search"| Vec
```

### Backend components

```mermaid
flowchart TB
    subgraph controller
        AuthC[AuthController]
        ProdC[ProductController]
        OrdC[OrderController]
        ChatC[ChatBotController]
        AdmC[AdminController]
    end
    subgraph service
        AuthS[AuthService]
        ProdS[ProductService]
        GenS[ProductGenerationService]
        OrdS[OrderService]
        ChatS[ChatBotService]
        ImgS[AIImageGeneratorService]
    end
    subgraph vector
        Docs[VectorDocs]
        Lis[VectorIndexListener]
        Rei[VectorIndexService]
    end
    subgraph repo
        UserR[UserRepo]
        ProdR[ProductRepo]
        OrdR[OrderRepo]
    end
    subgraph security
        Jwt[JwtService]
        Filt[JwtAuthFilter]
        Cfg[SecurityConfig]
    end

    AuthC --> AuthS --> UserR
    AuthS --> Jwt
    ProdC --> ProdS --> ProdR
    ProdC --> GenS
    ProdS --> ImgS
    OrdC --> OrdS --> OrdR
    OrdS --> ProdR
    OrdS --> UserR
    ChatC --> ChatS
    AdmC --> Rei
    ProdS -. "event" .-> Lis
    OrdS -. "event" .-> Lis
    ProdS --> Docs
    OrdS --> Docs
    Cfg --> Filt --> Jwt
```

### Placing an order (end to end)

```mermaid
sequenceDiagram
    actor C as Customer
    participant FE as React SPA
    participant F as JwtAuthFilter
    participant OC as OrderController
    participant OS as OrderService
    participant DB as PostgreSQL
    participant L as VectorIndexListener
    participant V as pgvector

    C->>FE: Confirm checkout
    FE->>F: POST /api/orders/place with Bearer JWT
    F->>OC: authenticated as email with ROLE_USER
    OC->>OC: validate body
    OC->>OS: placeOrder(request, email from token)
    OS->>DB: BEGIN
    loop each product in ascending id order
        OS->>DB: SELECT FOR UPDATE (row lock)
        OS->>OS: check stock, then decrement
    end
    OS->>DB: INSERT order and items
    OS->>DB: COMMIT
    OS-->>L: upsert events published (run after commit)
    L->>V: delete old embedding, add new one
    OC-->>FE: 200 OrderResponse
    Note over OS,DB: Not enough stock on any line means ROLLBACK and 409 Conflict
```

### Paying for an order

```mermaid
sequenceDiagram
    actor C as Customer
    participant FE as React SPA
    participant PC as PaymentController
    participant PS as PaymentService
    participant DB as PostgreSQL
    participant G as Dummy gateway
    participant J as PaymentExpiryJob

    C->>FE: Enter card or UPI details
    FE->>PC: POST /api/payments/pay with an Idempotency-Key header
    PC->>PS: pay(orderId, email from token, details, key)
    PS->>DB: Has this key been used before?
    alt key already used
        PS-->>FE: The first result again, no new charge
    else new attempt
        PS->>DB: BEGIN and lock the order row
        PS->>PS: Check owner, status PLACED, payment PENDING, deadline not passed
        PS->>G: charge(amount computed from the order items)
        G-->>PS: success or declined
        PS->>DB: Save the attempt (last four digits only)
        PS->>DB: On success the order becomes PAID, then COMMIT
        PS-->>FE: 200 when paid, 402 with the reason when declined
    end
    Note over J,DB: Every minute, unpaid orders past their deadline are cancelled and their stock returns
```

### RAG support chatbot (data isolation)

```mermaid
sequenceDiagram
    participant U as Logged-in user
    participant CC as ChatBotController
    participant CS as ChatBotService
    participant V as pgvector
    participant LLM as GPT-4o

    U->>CC: GET /api/chat/ask with Bearer JWT
    CC->>CS: getBotResponse(message, email from token)
    CS->>V: similarity search topK 5 with metadata filter
    Note over CS,V: filter = type is product, OR type is order AND ownerEmail is caller
    V-->>CS: only documents this user may see
    CS->>LLM: prompt template + retrieved context + question
    LLM-->>CS: answer
    CS-->>U: plain-text reply
```

### Database (ERD)

```mermaid
erDiagram
    APP_USER |o--o{ ORDERS : places
    ORDERS ||--|{ ORDER_ITEM : contains
    PRODUCT ||--o{ ORDER_ITEM : "ordered as"
    ORDERS ||--o{ PAYMENT : "paid by"

    APP_USER {
        bigint id PK
        varchar email UK
        varchar full_name
        varchar password_hash "BCrypt"
        varchar role "USER or ADMIN"
        timestamp created_at
        varchar phone "saved delivery details"
        varchar address_line1
        varchar address_line2
        varchar city
        varchar state
        varchar pincode
    }
    ORDERS {
        bigint id PK
        varchar order_id UK "ORD plus 10 chars"
        varchar customer_name
        varchar email
        varchar status "enum stored as text"
        date order_date
        bigint user_id FK "null for legacy rows"
        varchar shipping_phone "copy of the checkout details"
        varchar shipping_line1
        varchar shipping_line2
        varchar shipping_city
        varchar shipping_state
        varchar shipping_pincode
        date expected_delivery_date "sent by the admin"
        varchar payment_status "PENDING PAID REFUNDED VOIDED"
        varchar payment_method "CARD or UPI"
        varchar payment_reference "gateway transaction id"
        timestamp created_at
        timestamp payment_deadline "unpaid orders are cancelled after this"
        timestamp paid_at
    }
    ORDER_ITEM {
        bigint id PK
        int product_id FK
        bigint order_id FK
        int quantity
        numeric total_price
    }
    PAYMENT {
        bigint id PK
        varchar payment_id UK
        bigint order_id FK
        numeric amount
        varchar currency
        varchar method
        varchar status "SUCCEEDED FAILED REFUNDED"
        varchar gateway_transaction_id
        varchar failure_code
        varchar failure_message
        varchar card_brand
        varchar last4 "never the full card number"
        varchar upi_id "masked"
        varchar idempotency_key UK
        varchar refund_id
        timestamp created_at
        timestamp refunded_at
    }
    PRODUCT {
        int id PK
        varchar name
        text description
        varchar brand
        numeric price
        varchar category
        timestamp release_date
        boolean product_available
        int stock_quantity
        varchar image_name
        varchar image_type
        lob product_image
    }
    VECTOR_STORE {
        text id PK
        text content
        jsonb metadata "type, productId, orderId, ownerEmail"
        vector embedding "1536 dims, HNSW cosine"
    }
```

`vector_store` has no foreign keys: it is a derived index rebuilt from the relational tables (see *Re-index* below). A `payment` row is one attempt, so a declined card followed by a successful one gives an order two rows.

## Key engineering decisions

| Decision | Why |
|---|---|
| Pessimistic locking, fixed lock order | Stock is a hot, contended counter. `SELECT … FOR UPDATE` serialises buyers of the same product; locking rows in ascending id order makes deadlocks impossible between multi-item orders. |
| `@Transactional` order placement | All lines are reserved or none are. A failing line rolls back earlier decrements (covered by an integration test). |
| Vector updates via after-commit events | The relational DB is the source of truth. The index is updated only for committed data and never inside a DB transaction. If OpenAI is down, the order still succeeds and the index can be repaired with `POST /api/admin/reindex`. |
| Metadata-filtered retrieval | Authorisation belongs in the data layer. Filtering the vector query means private data never enters the prompt, which defeats prompt-injection attempts to extract it. |
| PII minimisation in embeddings | Customer name and email are stored as metadata (not embedded), so they are never sent to the embedding API. |
| JWT + stateless sessions | Fits a decoupled SPA + REST API and scales horizontally with no session store. Role is a signed claim; tampering invalidates the signature. |
| Uniform login error | "Invalid email or password" for both unknown email and wrong password prevents account enumeration. |
| Roles never come from the client | Registration always creates `USER`; the first `ADMIN` is seeded from environment variables (no mass-assignment escalation). |
| Ownership-scoped queries | A customer asking for someone else's order gets `404`, not `403`, so order IDs can't be probed. |
| Structured LLM output + normalizer | The AI product draft is deserialised into a record and then clamped to valid values (allowed category, ISO date, non-negative numbers). LLM output is treated as untrusted input. |
| Order first, then pay, with a deadline | Stock is reserved when the order is placed and the customer has 15 minutes to pay. A scheduled job cancels unpaid orders and returns the stock, so an abandoned checkout cannot hold items. It locks each order row and re-checks it, so it is safe if the customer pays at that moment or several instances run. |
| Payment gateway behind an interface | The shop only knows `PaymentGateway`. The dummy gateway can be swapped for a real provider adapter in one configuration class. |
| Idempotency keys | A retried payment request returns the first result instead of charging twice. The key is unique in the database, and the order row lock closes the race between two simultaneous requests. |
| Amount computed on the server | The charge is calculated from the order items, never taken from the browser. |
| Card data is never kept | Card numbers and CVVs are not stored or logged (`toString` is redacted). Only the brand and last four digits are saved. A real integration would tokenize in the browser so card data never reaches this server. |
| Refund inside the cancellation | Cancelling a paid order refunds it in the same transaction. If the refund fails, the cancellation is aborted instead of leaving money and stock out of step. |
| Address copied onto the order | Later profile edits never change an existing order or where it is delivered. |
| Delivery date: admin decides, system suggests | The estimator uses pincode zones, a packing day and no Sunday delivery to suggest a date. The admin sends the final one, so the customer sees a date a person confirmed. |

## Frontend design system

The interface follows a small, strict set of rules so every screen feels consistent:

- **Typography:** one typeface (Geist, bundled locally). Every piece of text uses a named style (`heading-1` to `heading-6`, `title-1` to `title-5`, `body-1` to `body-6`, `button-lg` to `button-xsm`, `caption-1` to `caption-5`) built only from Tailwind's default type scale.
- **Tokens:** spacing, corner radius and dark theme backgrounds come from fixed sets. Nested shapes use the radius formula (inner radius = outer radius minus the gap).
- **Motion:** one decelerating curve for everything, only `transform` and `opacity` are animated, scroll reveals use `IntersectionObserver` (no scroll listeners), and `prefers-reduced-motion` swaps movement for a plain fade.
- **States:** every control has hover, active and visible focus states. Lists show skeletons while loading, composed empty states, and inline errors. There are no browser `alert` or `confirm` popups.
- **Accessibility:** skip link, semantic landmarks, labelled form fields with inline errors, focus trapped and restored in dialogs, current page marked in the navigation, status never shown by color alone.
- **Landing page:** hero, catalog, problem and solution, benefits, how it works, a word by word tagline reveal, FAQ, and a closing call to action.

`npm run check:design` enforces the mechanical parts (spacing scale, arbitrary values, fonts, icon libraries, hyphens and filler words in copy, leftover `console` output). `npm run lint` runs ESLint. Both run in CI.

To rename the store, change `name` in `e-com-Frontend/src/config/brand.js` (and the title and Open Graph tags in `index.html`).

## Tech stack

**Backend:** Java 21, Spring Boot 3.5, Spring Web, Spring Data JPA (Hibernate), Spring Security, JJWT, Bean Validation, Spring AI 1.0 (OpenAI chat / embeddings / images, pgvector store), springdoc-openapi, Lombok
**Frontend:** React 18, Vite, Tailwind CSS 4, React Router, Axios, Phosphor icons, Geist (self hosted). Nothing is loaded from a CDN.
**Data:** PostgreSQL 16 with the pgvector extension (HNSW index, cosine distance)
**DevOps / quality:** Docker, Docker Compose, GitHub Actions, JUnit 5, Mockito, Testcontainers

## API reference

Interactive docs: `http://localhost:8080/swagger-ui.html` (use **Authorize** and paste the token from `/api/auth/login`).

| Method | Path | Access |
|---|---|---|
| POST | `/api/auth/register` | public |
| POST | `/api/auth/login` | public |
| GET | `/api/products`, `/api/product/{id}`, `/api/product/{id}/image` | public |
| GET | `/api/products/smart-search?query=` | public |
| POST | `/api/product` (multipart), `PUT /api/product/{id}`, `DELETE /api/product/{id}` | ADMIN |
| POST | `/api/product/generate-description`, `/generate-image`, `/generate-product` | ADMIN |
| POST | `/api/orders/place` | logged in |
| GET | `/api/orders` | USER: own orders, ADMIN: all |
| POST | `/api/orders/{orderId}/cancel` | order owner or ADMIN |
| PATCH | `/api/orders/{orderId}/delivery-date` | ADMIN |
| POST | `/api/payments/pay` (header `Idempotency-Key`) | logged in, order owner |
| GET, PUT | `/api/profile` | logged in, own profile |
| PATCH | `/api/orders/{orderId}/status` | ADMIN |
| GET | `/api/chat/ask?message=` | logged in |
| POST | `/api/admin/reindex` | ADMIN |

Errors are JSON: `{"error": "...", "message": "..."}`; validation errors add a `fields` map.

## Getting started

### Option A: everything in Docker

```bash
cp .env.example .env        # fill in OPENAI_API_KEY, JWT_SECRET, POSTGRES_PASSWORD, ADMIN_*
docker compose up --build
```

UI `http://localhost:3000` · API `http://localhost:8080` · Swagger `http://localhost:8080/swagger-ui.html`

### Option B: local development

```bash
# 1. backend (Spring Boot starts the pgvector container from SpringEcomAI/docker-compose.yml itself)
export OPENAI_API_KEY=sk-...
export JWT_SECRET=$(openssl rand -base64 32)      # optional in dev: an ephemeral key is used if unset
export ADMIN_EMAIL=admin@example.com ADMIN_PASSWORD=change-me-too
cd SpringEcomAI && ./mvnw spring-boot:run

# 2. frontend
cd e-com-Frontend && cp .env.example .env && npm install && npm run dev      # http://localhost:5173
```

### Configuration

| Variable | Purpose |
|---|---|
| `OPENAI_API_KEY` | Chat, embeddings and image generation |
| `JWT_SECRET` | Base64 key, at least 32 bytes. If unset, an ephemeral key is generated (tokens die on restart) |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | Seed the first ADMIN account at startup (skipped if either is empty) |
| `SHIPPING_ORIGIN_PINCODE` | The pincode parcels are dispatched from. Only used to suggest delivery dates. Set your own (default 500001) |
| `app.payment.window-minutes` | Minutes a customer has to pay before an unpaid order is cancelled (default 15) |
| `POSTGRES_*` | Database name, user and password (Docker) |
| `app.cors.allowed-origins` | Allowed frontend origins (default `http://localhost:5173`) |

### Re-index (after upgrading from the old vector schema)

Older vector documents lacked the `type` / `ownerEmail` metadata, so the filtered queries won't see them. Log in as an admin and run once:

```bash
curl -X POST http://localhost:8080/api/admin/reindex -H "Authorization: Bearer <admin token>"
```

This rebuilds the whole index from the database and also repairs any drift.

## Testing

```bash
cd SpringEcomAI && ./mvnw verify
```

| Test class | Kind | Covers |
|---|---|---|
| `OrderServiceIntegrationTest` | Integration (Testcontainers, real PostgreSQL) | Two concurrent buyers of the last unit: exactly one succeeds. A failed multi-line order rolls back. Cancel restores stock once. Per-user order visibility. |
| `PaymentServiceTest` | Unit | Paying by card and UPI, declined attempts recorded and retryable, idempotent retries, paid orders cannot be paid twice, the payment window, ownership, refunds and voiding on cancel, only the last four digits kept |
| `DummyPaymentGatewayTest`, `DeliveryEstimatorTest` | Unit | Test cards and UPI rules, expiry and card validation; pincode zones, remote areas, packing day and Sunday rule |
| `ProfileServiceTest`, `PaymentExpiryJobTest` | Unit | Saving and clearing profile details; expiry job keeps going when one order fails |
| `SpringEcomAiApplicationTests` | Integration | Application context boots against PostgreSQL + pgvector |
| `SecurityRulesTest` | Web layer (MockMvc) | Who can call what (401 / 403 / 200), tampered and forged tokens, CORS, validation and error mapping |
| `OrderServiceTest` | Unit | Stock reservation, duplicate-line merging, lock ordering, cancel rules, status transitions |
| `ChatBotServiceTest` | Unit | The vector filter contains only products and the caller's own orders |
| `JwtServiceTest`, `AuthServiceTest` | Unit | Token signing, expiry and tampering; hashing; duplicate email; uniform login error |
| `VectorIndexListenerTest`, `ProductGenerationServiceTest`, `ProductDraftNormalizerTest`, `OrderStatusTest` | Unit | After-commit sync, AI draft validation, order state machine |

The integration tests are skipped automatically when Docker isn't available. The frontend build runs in CI (`npm run build`).

## Project structure

```
.
├── SpringEcomAI/                 Spring Boot API
│   └── src/main/java/com/lumora/shop/
│       ├── controller/           REST endpoints
│       ├── service/              business logic (orders, products, chatbot, auth, AI generation)
│       ├── repo/                 Spring Data JPA repositories
│       ├── model/ (+ dto/)       entities, enums, request/response records
│       ├── security/             JWT service, filter, security configuration
│       ├── vector/               vector documents, after-commit sync, re-index
│       ├── payment/              gateway interface, dummy gateway, expiry job
│       ├── shipping/             delivery date estimator
│       ├── exception/            custom exceptions + global handler
│       └── config/               ChatClient, VectorStore, OpenAPI, admin seeding
├── e-com-Frontend/               React SPA (Vite + Tailwind)
│   ├── src/ui/                   design system primitives (Button, Field, Dialog, toast, Reveal ...)
│   ├── src/components/           pages, plus home/ sections for the landing page
│   ├── src/config/brand.js       the store name, in one place
│   └── scripts/check-design.mjs  design rule checker (runs in CI)
├── docker-compose.yml            full stack (db + api + ui)
└── .github/workflows/ci.yml      build + test
```

## Known limitations and roadmap

Being explicit about the trade-offs:

- **Token handling:** the JWT lives in `localStorage` (simple, but readable by injected scripts); there are no refresh tokens, no server-side revocation, and no login rate limiting. A role change takes effect at the next login. Next steps: short-lived access token + httpOnly refresh cookie, login throttling.
- **Product images are stored in the database** (`@Lob`). Fine at this scale; object storage (S3/MinIO) plus lazy loading would be the next step.
- **No pagination** on product and order lists; **semantic search costs an LLM call per query** and the public search endpoint has no rate limit.
- **Eventual consistency of the index:** right after a commit there is a short window in which search results lag the database; failures are logged and repairable with `/api/admin/reindex`.
- **Frontend quality:** ESLint and the design rule check run in CI, but there are no automated component or end to end tests yet.
- **Payments are simulated.** The gateway is a dummy in test mode and no real money moves. Going live means writing one adapter for a real provider and tokenizing card details in the browser, so they never reach this server.
- **Delivery dates are estimates.** The suggestion is a heuristic from pincode zones, not a courier rate card; the admin sends the real date.
- **No email or SMS.** Customers see statuses and delivery dates in the app only.
- **Orders from before payments existed** have no payment state and keep working as before.
