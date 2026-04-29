# 🐘 QueryLens — Backend (Spring Boot + PostgreSQL)

> **PostgreSQL Query Intelligence Platform**
> Built by [Ganga Lova Raju Yerikireddy](https://github.com/gangalovaraju)
---

## What Is This?

This is the **REST API backend** for QueryLens — a tool that runs PostgreSQL's `EXPLAIN` (or `EXPLAIN ANALYZE`) on any `SELECT` query and returns a structured, actionable performance report.

The engine detects 22+ anti-patterns including sequential scans, missing indexes, leading-wildcard LIKE, multi-tenant problems, correlated subqueries, OFFSET pagination, and more.

The companion frontend repo: [`querylens-frontend`](https://github.com/gangalovaraju/querylens-frontend)

---

## Tech Stack

| Layer       | Technology                                          |
|-------------|-----------------------------------------------------|
| Language    | Java 17                                             |
| Framework   | Spring Boot 3.2                                     |
| ORM         | Spring Data JPA / Hibernate (EntityManager)         |
| Database    | PostgreSQL 15+                                      |
| API Docs    | SpringDoc OpenAPI 2.3 / Swagger UI                  |
| Build       | Maven 3.9+                                          |
| Utilities   | Lombok, Spring Actuator, Jakarta Validation         |

---

## Project Structure

```
backend/
├── src/main/java/com/querylens/
│   ├── QueryLensApplication.java          # Entry point
│   ├── config/
│   │   └── WebConfig.java                 # CORS configuration
│   ├── controller/
│   │   └── QueryOptimizerController.java  # REST endpoints
│   ├── dto/
│   │   ├── QueryRequest.java              # Input DTO
│   │   └── QueryAnalysisResult.java       # Output DTO (22 fields)
│   ├── service/
│   │   └── QueryOptimizerService.java     # 22-rule analysis engine
│   └── exception/
│       └── GlobalExceptionHandler.java    # Error handling
├── src/main/resources/
│   └── application.yml                    # DB + server config
└── pom.xml
```

---

## Prerequisites

| Tool        | Version  | Download                                          |
|-------------|----------|---------------------------------------------------|
| Java (JDK)  | 17+      | https://adoptium.net                              |
| Maven       | 3.9+     | https://maven.apache.org/download.cgi             |
| PostgreSQL  | 15+      | https://www.postgresql.org/download/              |

---

## Setup & Run

### Step 1 — Clone the repo

```bash
git clone https://github.com/gangalovaraju/querylens-backend.git
cd querylens-backend
```

### Step 2 — Create the PostgreSQL database

Connect to PostgreSQL as a superuser:

```bash
psql -U postgres
```

Then run:

```sql
CREATE DATABASE querylens;
\c querylens
```

### Step 3 — Run the database init script

The `database/init.sql` file creates all tables and inserts demo data (multi-tenant HVAC + loan processing schema with realistic records).

```bash
psql -U postgres -d querylens -f database/init.sql
```

> ⚠️ **The init script must be run before starting the backend.** The app's `ddl-auto: validate` will fail if the schema is missing.

### Step 4 — Configure database credentials

Edit `src/main/resources/application.yml`:

```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/querylens
    username: postgres       # ← change to your PG username
    password: root           # ← change to your PG password
```

### Step 5 — Build and run

```bash
mvn clean install
mvn spring-boot:run
```

The server starts at: **http://localhost:8080**

---

## API Endpoints

| Method | Path                  | Description                                   |
|--------|-----------------------|-----------------------------------------------|
| POST   | `/api/query/analyze`  | Analyze a SQL query with EXPLAIN              |
| GET    | `/api/query/samples`  | Get 5 example queries for different scenarios |
| GET    | `/api/query/health`   | Health check                                  |
| GET    | `/swagger-ui.html`    | Interactive API documentation                 |
| GET    | `/api-docs`           | OpenAPI JSON spec                             |
| GET    | `/actuator/health`    | Spring Actuator health                        |

### POST /api/query/analyze — Request

```json
{
  "sql": "SELECT * FROM orders WHERE status = 'PENDING'",
  "analyze": false
}
```

Set `"analyze": true` to run `EXPLAIN ANALYZE` (this **executes** the query — use with care on production).

### POST /api/query/analyze — Response

```json
{
  "originalQuery": "SELECT * FROM orders WHERE status = 'PENDING'",
  "explainOutput": "Seq Scan on orders (cost=0.00..3500.00 rows=12000 width=80)...",
  "planType": "Sequential Scan",
  "estimatedCost": 3500.0,
  "executionTimeMs": 45,
  "hasSeqScan": true,
  "hasIndexScan": false,
  "hasIndexOnlyScan": false,
  "hasNestedLoop": false,
  "hasHashJoin": false,
  "hasMergeJoin": false,
  "hasBitmapHeapScan": false,
  "joinCount": 0,
  "hasSelectStar": true,
  "hasLeadingWildcardLike": false,
  "hasOrCondition": false,
  "hasMissingWhereOrLimit": false,
  "warnings": [
    "Sequential Scan detected — PostgreSQL is reading the entire table.",
    "No WHERE or LIMIT clause — this query may return all rows in the table."
  ],
  "suggestions": [
    "Add an index on the column(s) used in your WHERE clause to enable an Index Scan.",
    "Avoid SELECT * — specify only the columns you need to reduce I/O and improve index coverage."
  ]
}
```

---

## Analysis Rules (22 Checks)

| # | Rule                         | Type       |
|---|------------------------------|------------|
| 1 | Sequential Scan              | Warning    |
| 2 | Index Only Scan              | Suggestion |
| 3 | Hash Join (work_mem check)   | Suggestion |
| 4 | Merge Join                   | Suggestion |
| 5 | Nested Loop without Index    | Warning    |
| 6 | Bitmap Heap Scan             | Suggestion |
| 7 | Very high cost (>10,000)     | Warning    |
| 8 | Elevated cost (>3,000)       | Warning    |
| 9 | SELECT *                     | Suggestion |
| 10| Too many JOINs (>4)          | Warning    |
| 11| No WHERE or LIMIT            | Warning    |
| 12| OR conditions                | Suggestion |
| 13| Leading wildcard LIKE        | Warning    |
| 14| DISTINCT with multi-JOIN     | Warning    |
| 15| Correlated subquery          | Suggestion |
| 16| ORDER BY without LIMIT       | Suggestion |
| 17| GROUP BY on unindexed column | Suggestion |
| 18| NOT IN (NULL pitfall)        | Warning    |
| 19| OFFSET pagination            | Suggestion |
| 20| Function on indexed column   | Warning    |
| 21| Multi-tenant without index   | Suggestion |
| 22| HAVING without GROUP BY      | Warning    |

---

## Security

- Only `SELECT` and `WITH` (CTE) queries are accepted.
- Blocked keywords: `DROP`, `DELETE`, `TRUNCATE`, `INSERT`, `UPDATE`, `ALTER`, `CREATE`, `GRANT`, `REVOKE`, `EXECUTE`, `CALL`.
- Word-boundary regex prevents false positives (e.g., `SELECTED` is not blocked).

---

## Environment Variables (Optional)

Instead of editing `application.yml` directly, you can use environment variables:

```bash
export SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/querylens
export SPRING_DATASOURCE_USERNAME=postgres
export SPRING_DATASOURCE_PASSWORD=your_password
mvn spring-boot:run
```

---

## Running Tests

```bash
mvn test
```

---

## Troubleshooting

| Problem                          | Solution                                                              |
|----------------------------------|-----------------------------------------------------------------------|
| `SchemaManagementException`      | Run `database/init.sql` first. The schema must exist before startup. |
| `Connection refused`             | Make sure PostgreSQL is running on port 5432.                        |
| `password authentication failed` | Check `application.yml` credentials match your PostgreSQL user.      |
| Port 8080 already in use         | Change `server.port` in `application.yml` or kill the other process. |
| CORS error from frontend         | Verify the frontend URL is listed in `WebConfig.java`.               |

---

## Author

**Ganga Lova Raju Yerikireddy** — Java Full Stack Developer

- GitHub: [@gangalovaraju](https://github.com/gangalovaraju)
- LinkedIn: [gangalovaraju](https://linkedin.com/in/gangalovaraju)

---
