# 💸 ExpenseTracker API

A secure, production-ready **expense tracking REST API** built with **Java Spring Boot**, integrated with **Amazon RDS (MySQL)**, and deployed to **AWS Elastic Beanstalk**.  
It includes robust user authentication (JWT + OAuth2), personalized expense tracking, and thorough testing with JUnit and Mockito.

---
## Credentials

## Username: user@testing.com
## Password: User123!


## 🌐 Live Demo

**Base URL**  
http://expensetracker-env.eba-2mpjph9f.us-east-2.elasticbeanstalk.com

**Swagger UI (if enabled)**  
http://expensetracker-env.eba-2mpjph9f.us-east-2.elasticbeanstalk.com/swagger-ui/index.html

**Live Site Hosted on AWS S3**

http://expensefrontendreal.s3-website-us-east-1.amazonaws.com/login

> Use Postman or connect your frontend client to interact with the API endpoints.

---

## ⚙️ Tech Stack

- **Java 17**
- **Spring Boot 3**
- **Spring Security** (JWT + OAuth2)
- **Amazon RDS** (MySQL)
- **AWS Elastic Beanstalk**
- **Spring Data JPA**
- **Maven**
- **JUnit & Mockito**
- **Postman**
- **Github Actions**
- **Swagger (OpenAPI 3)**

---

## ✅ Key Features

- **Authentication**
  - Secure signup and login with JWT
  - Passwords encrypted with BCrypt
  - OAuth2 login (e.g. Google) supported
- **Expense Management**
  - CRUD operations for expenses
  - User-specific data access
- **Testing**
  - Unit testing with JUnit
  - Mocking with Mockito
- **Deployment**
  - Packaged as `.jar` and deployed to AWS Elastic Beanstalk
  - Connected to Amazon RDS (MySQL)
  - Configured via environment variables

---

## 🤖 AI Expense Agent

The chat assistant (`POST /api/chat`) is a **tool-calling agent**, not a single prompt.
The model gets the user's question plus a menu of tools, decides which to call, sees the
results, and repeats until it can answer.

```
User message ──▶ ChatAIController ──▶ ExpenseAgentService (loop, max 6 steps)
                                         │  ▲
                          tool request   │  │ tool result (JSON)
                                         ▼  │
                                     ExpenseTools ──▶ ExpenseService / MySQL
                                         │
                                  OpenAI (gpt-4o-mini)
```

| Tool | What it does | Writes data? |
|---|---|---|
| `get_expenses` | List expenses, filtered by date range / category | No |
| `get_spending_summary` | Total + per-category breakdown for a date range | No |
| `draft_expense` | Validates a new expense and returns it as a draft | **No** |

**Human in the loop:** the agent can never save an expense by itself. `draft_expense`
returns a `pendingExpense` to the frontend, which shows it with **Confirm / Cancel**.
Only Confirm calls the normal `POST /api/expenses/create` endpoint.

**Safety rails**
- Tools always run as the authenticated user (email from the JWT, never from the model).
- `MAX_STEPS` caps the loop, so a confused model can't loop forever or run up costs.
- Tool errors (bad date, unknown category) go back to the model as readable JSON instead of crashing.
- Client-sent chat history is limited to user/assistant text, so it can't inject system prompts.
- OpenAI calls have connect/read timeouts.
- Per-user rate limit on `/api/chat` (returns `429` when exceeded).

**Config**

| Env var | Default | Purpose |
|---|---|---|
| `OPENAI_API_KEY` | (required) | OpenAI key |
| `OPENAI_MODEL` | `gpt-4o-mini` | Model used by the agent |
| `CHAT_RATE_LIMIT_PER_MINUTE` | `20` | Max chat messages per user per minute (429 after that) |

**Request / response**
```json
// POST /api/chat
{ "message": "I spent 12 on lunch", "history": [{ "role": "user", "content": "hi" }] }

// 200 OK
{ "response": "Lunch, $12.00, Food, Dec 20. Tap Confirm to save it.",
  "pendingExpense": { "title": "Lunch", "amount": 12.0, "category": "Food", "date": "2026-12-20" } }
```

---

## 📬 API Endpoints

**Base path: `/api`**

| Method | Endpoint            | Description                     |
|--------|---------------------|---------------------------------|
| POST   | `/auth/signup`      | Register a new user             |
| POST   | `/auth/login`       | Authenticate and get JWT        |
| GET    | `/expenses`         | Retrieve all user expenses      |
| POST   | `/expenses`         | Create a new expense            |
| PUT    | `/expenses/{id}`    | Update an expense by ID         |
| DELETE | `/expenses/{id}`    | Delete an expense by ID         |

> Endpoints under `/expenses` require `Authorization: Bearer <JWT>` in headers.

---

## 🗂️ Project Structure
src/
├── config/ # Spring Security configuration
├── controller/ # REST API endpoints
├── model/ # Entity classes
├── repository/ # JPA repositories
├── service/ # Business logic
├── security/ # JWT filter and utility classes
├── dto/ # Data transfer objects
└── test/ # JUnit and Mockito test cases

w
---

## 🛠️ Running the App Locally

1. Clone the repository:
   ```bash
   git clone https://github.com/yourusername/expensetracker-api.git
   cd expensetracker-api

2. Set up your local MySQL database or connect to RDS.

3. Configure your application.properties or use environment variables.
4. Build and run:

bash
Copy
Edit
./mvnw clean package
java -jar target/expensetracker-0.0.1-SNAPSHOT.jar

🔐 Environment Variables
Set these in your local environment or through AWS Elastic Beanstalk → Configuration → Software → Environment Properties:
SPRING_DATASOURCE_URL=jdbc:mysql://your-db-host:3306/expensetracker
SPRING_DATASOURCE_USERNAME=your-db-username
SPRING_DATASOURCE_PASSWORD=your-db-password
jwt.secret=your-jwt-secret-key
spring.security.oauth2.client.registration.google.client-id=your-google-client-id
spring.security.oauth2.client.registration.google.client-secret=your-google-client-secret




