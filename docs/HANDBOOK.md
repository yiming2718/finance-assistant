# 個人理財助理(Personal Finance Assistant) 專案手冊

> 整理日期：2026-11-27
> 範圍：Day 1（資料庫設計）到 Day 5（註冊、登入與 JWT）
> 目標：一個月內完成可放上 GitHub 的後端作品，用來從資料庫程式開發轉職後端工程師。

---

## 0. 專案總覽

### 0.1 技術選型

| 項目 | 選擇 | 理由 |
|---|---|---|
| 語言/框架 | Java 21 / Spring Boot 4.1.x | 台灣後端職缺最多，也是最熟的語言 |
| 資料庫 | Oracle Database Free（Docker） | 已熟悉的資料庫，開發階段免費 |
| 資料存取 | Spring Data JPA + 少量原生 SQL | 同時展示 ORM 與 SQL 能力 |
| 遷移(Migration) | Flyway | 資料庫版本管理 |
| 認證 | Spring Security + JWT（Resource Server） | 後端面試必問 |
| API 文件 | springdoc-openapi（Swagger UI） | 沒有前端，這就是操作介面 |
| 測試 | JUnit 5 + Mockito + Testcontainers | 單元測試 + 對真實 Oracle 的整合測試 |
| 容器 | Docker Compose | `docker compose up` 一行啟動資料庫 |

### 0.2 功能範圍

- **Phase 1（本手冊涵蓋）**：使用者認證、帳戶、分類、收入/支出/轉帳、餘額、分頁篩選查詢
- **Phase 1 待做**：預算與月報表、Dockerfile、GitHub Actions CI、README
- **選做**：定期交易（排程）、CSV 匯入
- **Roadmap（只寫在 README，不實作）**：花費分析、投資建議、儲蓄目標、退休試算、選股參考

### 0.3 最終專案結構

```
finance-assistant/
├─ docker-compose.yml
├─ .env.example
├─ .gitignore
├─ README.md
├─ pom.xml
└─ src/
   ├─ main/
   │  ├─ java/com/example/finance/
   │  │  ├─ FinanceAssistantApplication.java
   │  │  ├─ ping/            PingController / PingService / PingRepository / PingResponse
   │  │  ├─ account/         Account / AccountType / AccountRepository / AccountService /
   │  │  │                   AccountController / AccountNotFoundException / dto/
   │  │  ├─ category/        Category / CategoryType / CategoryRepository / CategoryService /
   │  │  │                   CategoryController / dto/
   │  │  ├─ transaction/     Transaction / TxnType / TransactionRepository / TransactionService /
   │  │  │                   TransactionController / dto/
   │  │  ├─ user/            User / UserRepository
   │  │  ├─ auth/            AuthService / AuthController / dto/
   │  │  ├─ security/        SecurityConfig / JwtConfig / JwtProperties / JwtService /
   │  │  │                   TokenResponse / CurrentUserId / OpenApiConfig
   │  │  └─ common/          GlobalExceptionHandler / ResourceNotFoundException /
   │  │                      BusinessRuleException / ConflictException /
   │  │                      AuthenticationFailedException / PageResponse
   │  └─ resources/
   │     ├─ application.yml
   │     └─ db/migration/    V1__init.sql / V2__fix_import_hash_unique.sql
   └─ test/java/com/example/finance/
      ├─ TestcontainersConfiguration.java
      ├─ account/AccountServiceTest.java
      ├─ security/JwtServiceTest.java
      ├─ auth/AuthServiceIntegrationTest.java
      └─ transaction/TransactionServiceIntegrationTest.java
```

> **依功能分包，不是依層級分包**：相關程式碼放在一起，改一個功能不用在三個資料夾之間跳來跳去，之後要拆成獨立服務也比較容易。

### 0.4 一個請求的生命週期（面試必問）

```
HTTP 請求
  └► Spring Security FilterChain
       └► BearerTokenAuthenticationFilter：取出 Authorization 標頭中的 token
            └► JwtDecoder：驗證簽章(signature)、到期時間、簽發者
                 └► 通過：建立 Authentication，放進 SecurityContext
                      └► DispatcherServlet ► Controller（參數驗證 @Valid）
                           └► Service（@Transactional 交易邊界、業務規則）
                                └► Repository ► Oracle
失敗：在 FilterChain 階段直接回 401，不會進到你的程式
例外：由 @RestControllerAdvice 統一轉成 ProblemDetail（RFC 9457）
```

---

## Day 1：ER 圖與資料表設計

### 1.1 ER 圖

```mermaid
erDiagram
  USERS ||--o{ ACCOUNTS : owns
  USERS ||--o{ CATEGORIES : defines
  USERS ||--o{ BUDGETS : sets
  ACCOUNTS ||--o{ TRANSACTIONS : records
  CATEGORIES ||--o{ TRANSACTIONS : classifies
  CATEGORIES ||--o{ BUDGETS : limits
  ACCOUNTS ||--o{ RECURRING_RULES : schedules
  USERS {
    NUMBER id PK
    VARCHAR2 email UK
    VARCHAR2 password_hash
    TIMESTAMP created_at
  }
  ACCOUNTS {
    NUMBER id PK
    NUMBER user_id FK
    VARCHAR2 name
    VARCHAR2 account_type
    NUMBER opening_balance
    NUMBER version
  }
  CATEGORIES {
    NUMBER id PK
    NUMBER user_id FK
    VARCHAR2 name
    VARCHAR2 category_type
  }
  TRANSACTIONS {
    NUMBER id PK
    NUMBER account_id FK
    NUMBER category_id FK
    NUMBER amount
    VARCHAR2 txn_type
    DATE txn_date
    VARCHAR2 transfer_group_id
    VARCHAR2 import_hash
  }
  BUDGETS {
    NUMBER id PK
    NUMBER user_id FK
    NUMBER category_id FK
    VARCHAR2 budget_month
    NUMBER limit_amount
  }
  RECURRING_RULES {
    NUMBER id PK
    NUMBER account_id FK
    NUMBER category_id FK
    NUMBER amount
    NUMBER day_of_month
  }
```

### 1.2 設計決策與理論

**從需求中的名詞找出實體(Entity)**
使用者管理帳戶，在帳戶中記錄交易，交易屬於分類，分類每月可設預算，另有每月自動發生的定期交易，共 6 張表。一對多關係的實作方式永遠是：在「多」的那一方放外鍵(FK)指向「一」的那一方。

**主鍵用代理鍵(surrogate key)，不用 email**
自然鍵(natural key，如 email)可能被修改，而主鍵被很多表引用，一改就要連動修改所有外鍵。所以主鍵用無業務意義、永不變動的流水號，email 另外加唯一約束(UK)。Oracle 12c 之後用 `GENERATED ALWAYS AS IDENTITY`，不用再手動建 SEQUENCE + TRIGGER。

**金額用 `NUMBER(19,2)`，Java 端用 `BigDecimal`**
`double` 以二進位表示小數，`0.1 + 0.2` 會得到 `0.30000000000000004`。金流差一分錢就是 bug。

**金額帶正負號，轉帳拆成兩列**
收入存正、支出存負；轉帳是「一列扣、一列加」，用同一個 `transfer_group_id` 連起來。好處是每筆交易只影響一個帳戶，所有統計查詢都統一。兩列必須同時成功或同時失敗，這就是 ACID 的原子性(Atomicity)。

**餘額不存，每次算（衍生資料 vs 儲存資料）**
餘額 = 期初餘額 + 該帳戶所有交易金額加總。若把餘額存成欄位，每筆交易都要「讀 → 改 → 寫」，併發時會有遺失更新(Lost Update)。由交易加總算出就沒有這個問題；代價是資料量大時 `SUM` 變慢，靠 `(account_id, txn_date)` 索引支撐，必要時再加快取。

**`import_hash`**：為 CSV 匯入的冪等性(idempotency)預留，同一份檔案重複匯入不會重複記帳。

**`accounts.version`**：樂觀鎖(optimistic locking)用，JPA 的 `@Version` 會自動維護。

**約束是最後一道防線**：`PRIMARY KEY`、`FOREIGN KEY`、`UNIQUE`、`NOT NULL`、`CHECK` 在程式有 bug、有人直接改資料、多個服務寫同一資料庫時依然有效。

**Oracle 注意事項**
- 欄位名避開保留字：用 `txn_date` 不用 `date`、`txn_type` 不用 `type`
- 23ai 之前沒有原生 BOOLEAN，用 `NUMBER(1)` + CHECK
- **空字串等於 NULL**（與 PostgreSQL / MySQL 最大差異之一）
- Oracle **不會**自動替外鍵建索引，要手動建
- 複合索引的欄位順序很重要，最常用的過濾條件放前面

### 1.3 `V1__init.sql`

```sql
CREATE TABLE users (
  id             NUMBER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  email          VARCHAR2(255) NOT NULL,
  password_hash  VARCHAR2(100) NOT NULL,
  created_at     TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL,
  CONSTRAINT uk_users_email UNIQUE (email)
);

CREATE TABLE accounts (
  id               NUMBER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  user_id          NUMBER NOT NULL,
  name             VARCHAR2(100) NOT NULL,
  account_type     VARCHAR2(20) NOT NULL,
  opening_balance  NUMBER(19,2) DEFAULT 0 NOT NULL,
  version          NUMBER DEFAULT 0 NOT NULL,
  CONSTRAINT fk_accounts_user FOREIGN KEY (user_id) REFERENCES users(id),
  CONSTRAINT ck_accounts_type CHECK (account_type IN ('CASH','BANK','CREDIT_CARD','INVESTMENT'))
);

CREATE TABLE categories (
  id             NUMBER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  user_id        NUMBER NOT NULL,
  name           VARCHAR2(100) NOT NULL,
  category_type  VARCHAR2(10) NOT NULL,
  CONSTRAINT fk_categories_user FOREIGN KEY (user_id) REFERENCES users(id),
  CONSTRAINT ck_categories_type CHECK (category_type IN ('INCOME','EXPENSE')),
  CONSTRAINT uk_categories UNIQUE (user_id, name, category_type)
);

CREATE TABLE transactions (
  id                 NUMBER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  account_id         NUMBER NOT NULL,
  category_id        NUMBER,
  amount             NUMBER(19,2) NOT NULL,
  txn_type           VARCHAR2(10) NOT NULL,
  txn_date           DATE NOT NULL,
  description        VARCHAR2(255),
  transfer_group_id  VARCHAR2(36),
  import_hash        VARCHAR2(64),
  created_at         TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL,
  CONSTRAINT fk_txn_account  FOREIGN KEY (account_id)  REFERENCES accounts(id),
  CONSTRAINT fk_txn_category FOREIGN KEY (category_id) REFERENCES categories(id),
  CONSTRAINT ck_txn_type CHECK (txn_type IN ('INCOME','EXPENSE','TRANSFER')),
  CONSTRAINT uk_txn_import UNIQUE (account_id, import_hash)
);

CREATE INDEX idx_txn_account_date ON transactions(account_id, txn_date);
CREATE INDEX idx_txn_category     ON transactions(category_id);
CREATE INDEX idx_txn_transfer     ON transactions(transfer_group_id);

CREATE TABLE budgets (
  id            NUMBER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  user_id       NUMBER NOT NULL,
  category_id   NUMBER NOT NULL,
  budget_month  VARCHAR2(7) NOT NULL,
  limit_amount  NUMBER(19,2) NOT NULL,
  CONSTRAINT fk_budget_user     FOREIGN KEY (user_id)     REFERENCES users(id),
  CONSTRAINT fk_budget_category FOREIGN KEY (category_id) REFERENCES categories(id),
  CONSTRAINT uk_budget UNIQUE (user_id, category_id, budget_month)
);

CREATE TABLE recurring_rules (
  id            NUMBER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  account_id    NUMBER NOT NULL,
  category_id   NUMBER,
  amount        NUMBER(19,2) NOT NULL,
  day_of_month  NUMBER(2) NOT NULL,
  description   VARCHAR2(255),
  active        NUMBER(1) DEFAULT 1 NOT NULL,
  CONSTRAINT fk_rec_account  FOREIGN KEY (account_id)  REFERENCES accounts(id),
  CONSTRAINT fk_rec_category FOREIGN KEY (category_id) REFERENCES categories(id),
  CONSTRAINT ck_rec_day CHECK (day_of_month BETWEEN 1 AND 28)
);
```

### 1.4 `V2__fix_import_hash_unique.sql`（Day 4 補上的修正）

**問題**：Oracle 的複合唯一約束遇到 NULL 時，只有「所有欄位都是 NULL」才會略過；`(1, NULL)` 與 `(1, NULL)` 會被視為重複。手動記帳的交易 `import_hash` 是 NULL，所以同一帳戶的第二筆交易就會違反 `uk_txn_import`。PostgreSQL / MySQL 則是只要有一欄為 NULL 就不參與比較。

**修正**：用函數索引(function-based index)，讓沒有 `import_hash` 的列兩欄都變成 NULL，不放進唯一索引。

```sql
ALTER TABLE transactions DROP CONSTRAINT uk_txn_import;

CREATE UNIQUE INDEX uk_txn_import ON transactions (
  CASE WHEN import_hash IS NOT NULL THEN account_id END,
  CASE WHEN import_hash IS NOT NULL THEN import_hash END
);
```

> **Flyway 規則**：已套用的遷移檔絕對不能再改（會用 checksum 偵測並拒絕啟動）。要改就新增新版本的檔案。開發階段若搞壞了，可以 `docker compose down -v` 重建。

---

## Day 2：專案骨架、Docker Compose 與第一支 API

### 2.1 建立專案（start.spring.io）

| 欄位 | 值 |
|---|---|
| Project / Language | Maven / Java |
| Spring Boot | 4.1.x 穩定版（不選 SNAPSHOT / M / RC） |
| Group / Artifact | `com.example` / `finance-assistant` |
| Package name | `com.example.finance` |
| Java | 21 |

Dependencies：Spring Web、Spring Data JPA、Validation、Spring Boot Actuator、Flyway Migration、Oracle Driver。

### 2.2 `pom.xml` 依賴總表（含後續各天新增）

```xml
<!-- Initializr 產生的 -->
<!-- spring-boot-starter-webmvc, spring-boot-starter-data-jpa, spring-boot-starter-validation,
     spring-boot-starter-actuator, spring-boot-starter-flyway, ojdbc11 -->

<!-- Day 2：Flyway 需要這個才認得 Oracle（版本由 Spring Boot 管理） -->
<dependency>
    <groupId>org.flywaydb</groupId>
    <artifactId>flyway-database-oracle</artifactId>
</dependency>

<!-- Day 3：Swagger UI（不在 Spring Boot 版本管理內，要寫版本；Boot 4 搭配 springdoc 3.x） -->
<dependency>
    <groupId>org.springdoc</groupId>
    <artifactId>springdoc-openapi-starter-webmvc-ui</artifactId>
    <version>3.0.3</version>
</dependency>

<!-- Day 4：Testcontainers（版本由 Spring Boot 管理） -->
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-testcontainers</artifactId>
    <scope>test</scope>
</dependency>
<dependency>
    <groupId>org.testcontainers</groupId>
    <artifactId>testcontainers-oracle-free</artifactId>
    <scope>test</scope>
</dependency>

<!-- Day 5：安全性 -->
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-security</artifactId>
</dependency>
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-oauth2-resource-server</artifactId>
</dependency>
```

> **BOM（依賴管理）**：Spring Boot 內建一份「已測試過彼此相容」的版本清單，你只列出要用什麼，版本由它決定。

### 2.3 `docker-compose.yml`

```yaml
services:
  oracle:
    image: gvenzl/oracle-free:23-slim
    container_name: finance-oracle
    ports:
      - "1521:1521"
    environment:
      ORACLE_PASSWORD: ${ORACLE_SYS_PASSWORD}
      APP_USER: ${DB_USER}
      APP_USER_PASSWORD: ${DB_PASSWORD}
    volumes:
      - oracle-data:/opt/oracle/oradata
    healthcheck:
      test: ["CMD", "healthcheck.sh"]
      interval: 10s
      timeout: 5s
      retries: 30
      start_period: 60s

volumes:
  oracle-data:
```

`.env.example`（複製成 `.env`，並把 `.env` 加進 `.gitignore`）：

```
ORACLE_SYS_PASSWORD=sys_dev_pw
DB_USER=finance
DB_PASSWORD=finance_dev_pw
```

要點：
- `gvenzl/oracle-free` 是社群維護的 Oracle Database Free 映像檔，標籤有 `slim`、`faststart`、`full` 等組合。開發用 `23-slim` + volume 持久化；`faststart` 啟動快，適合拋棄式的測試容器。
- ARM（如 Apple Silicon）從 Oracle 23.5 Free 起支援。
- `APP_USER` 會建立應用程式專用使用者，**程式不要用 SYSTEM 帳號連線**（最小權限原則）。
- 映像檔約 4 GB，第一次下載需要時間。
- 設定與程式碼分離（Twelve-Factor App）：密碼放 `.env`，**絕不 commit 真實密碼**。

```bash
docker compose up -d
docker compose ps        # 等 STATUS 變成 healthy
```

### 2.4 `application.yml`

```yaml
spring:
  application:
    name: finance-assistant
  datasource:
    url: ${DB_URL:jdbc:oracle:thin:@//localhost:1521/FREEPDB1}
    username: ${DB_USER:finance}
    password: ${DB_PASSWORD:finance_dev_pw}
  jpa:
    hibernate:
      ddl-auto: validate
    open-in-view: false
  flyway:
    enabled: true

management:
  endpoints:
    web:
      exposure:
        include: health,info

# Day 5 新增
app:
  jwt:
    secret: ${JWT_SECRET:dev-only-secret-change-me-dev-only-secret}
    access-token-minutes: 30
```

要點：
- `${DB_URL:預設值}`：優先讀環境變數，沒有才用冒號後的預設值。
- 連線字串 `@//localhost:1521/FREEPDB1`：Oracle 現在用 **Service Name**（不是舊式 SID），開頭是 `@//`。
- `ddl-auto: validate`：Hibernate 只檢查 Entity 與資料表對不對得上，**不改資料表**；結構的唯一事實來源是 Flyway，不要用 `update`。
- `open-in-view: false`：關掉讓資料庫連線一直佔用到 HTTP 回應結束的預設行為。
- Actuator 只開放 `health`、`info`。

### 2.5 第一支 API：`GET /api/v1/ping`

走完整條鏈（Controller → Service → Repository → Oracle），同時驗證分層架構與資料庫連線。

```java
// ping/PingResponse.java
package com.example.finance.ping;

public record PingResponse(String status, String dbTime) {}
```

```java
// ping/PingRepository.java
package com.example.finance.ping;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PingRepository {

    private final JdbcTemplate jdbc;

    public PingRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public String currentDbTime() {
        return jdbc.queryForObject(
            "SELECT TO_CHAR(SYSTIMESTAMP, 'YYYY-MM-DD HH24:MI:SS') FROM dual",
            String.class);
    }
}
```

```java
// ping/PingService.java
package com.example.finance.ping;

import org.springframework.stereotype.Service;

@Service
public class PingService {

    private final PingRepository pingRepository;

    public PingService(PingRepository pingRepository) {
        this.pingRepository = pingRepository;
    }

    public PingResponse ping() {
        return new PingResponse("OK", pingRepository.currentDbTime());
    }
}
```

```java
// ping/PingController.java
package com.example.finance.ping;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class PingController {

    private final PingService pingService;

    public PingController(PingService pingService) {
        this.pingService = pingService;
    }

    @GetMapping("/ping")
    public PingResponse ping() {
        return pingService.ping();
    }
}
```

核心觀念：
- **分層架構**：Controller 只處理 HTTP（路由、參數、狀態碼）；Service 放業務邏輯與交易邊界；Repository 只負責資料存取。每層只認識下一層，測試時可單獨替換。
- **依賴注入(Dependency Injection)與控制反轉(IoC)**：沒有寫 `new PingService(...)`，Spring 啟動時掃描 `@Service`、`@Repository`、`@RestController` 建立物件並把依賴傳進建構子。用**建構子注入**而不是欄位 `@Autowired`：欄位可以 `final`，不啟動 Spring 也能 new 出來做單元測試。
- **API 路徑加 `/v1`**：之後有不相容的修改可開 `/v2`，不破壞舊客戶端。
- **`record`**：Java 16+ 不可變資料載體，適合當 DTO。

### 2.6 啟動與驗證

```bash
./mvnw spring-boot:run          # Windows cmd：mvnw.cmd spring-boot:run
curl http://localhost:8080/api/v1/ping
curl http://localhost:8080/actuator/health
```

```sql
-- 以 finance 帳號連 localhost:1521/FREEPDB1
SELECT table_name FROM user_tables;
SELECT * FROM flyway_schema_history;
```

`.gitignore` 補上：

```
.env
target/
.idea/
*.iml
```

---

## Day 3：帳戶(Account) CRUD

### 3.1 共用：統一例外處理

```java
// common/ResourceNotFoundException.java
package com.example.finance.common;

public class ResourceNotFoundException extends RuntimeException {
    public ResourceNotFoundException(String resource, Long id) {
        super(resource + " not found: " + id);
    }
}
```

```java
// common/BusinessRuleException.java
package com.example.finance.common;

public class BusinessRuleException extends RuntimeException {
    public BusinessRuleException(String message) { super(message); }
}
```

```java
// common/ConflictException.java
package com.example.finance.common;

public class ConflictException extends RuntimeException {
    public ConflictException(String message) { super(message); }
}
```

```java
// common/AuthenticationFailedException.java
package com.example.finance.common;

public class AuthenticationFailedException extends RuntimeException {
    public AuthenticationFailedException() { super("Invalid email or password"); }
}
```

```java
// common/PageResponse.java
package com.example.finance.common;

import java.util.List;

public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {}
```

```java
// common/GlobalExceptionHandler.java（最終版，已包含 Day 3 到 Day 5 的所有處理）
package com.example.finance.common;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(ResourceNotFoundException.class)
    public ProblemDetail handleNotFound(ResourceNotFoundException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(BusinessRuleException.class)
    public ProblemDetail handleBusinessRule(BusinessRuleException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, ex.getMessage());
    }

    @ExceptionHandler(ConflictException.class)
    public ProblemDetail handleConflict(ConflictException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(AuthenticationFailedException.class)
    public ProblemDetail handleAuthFailed(AuthenticationFailedException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, ex.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidation(MethodArgumentNotValidException ex) {
        Map<String, String> errors = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors()
            .forEach(e -> errors.putIfAbsent(e.getField(), e.getDefaultMessage()));
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Validation failed");
        pd.setProperty("errors", errors);
        return pd;
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ProblemDetail handleOptimisticLock(ObjectOptimisticLockingFailureException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
            "The resource was modified by another request. Please retry.");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail handleIntegrity(DataIntegrityViolationException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
            "The operation violates a data integrity rule.");
    }
}
```

要點：
- 沒有統一處理的話，例外會變成一大串 stack trace 的 500，既難看又洩漏內部資訊。
- `ProblemDetail` 是 RFC 9457 的標準錯誤格式。
- **不回傳 `DataIntegrityViolationException` 的原始訊息**：資料庫錯誤會暴露表名與約束名稱。內部細節寫 log，對外只給通用訊息。
- **400 vs 422**：400 是請求格式有問題；422 是格式正確但違反業務規則。

### 3.2 帳戶領域

```java
// account/AccountType.java
package com.example.finance.account;

public enum AccountType { CASH, BANK, CREDIT_CARD, INVESTMENT }
```

```java
// account/Account.java
package com.example.finance.account;

import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "accounts")
public class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false, length = 100)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "account_type", nullable = false, length = 20)
    private AccountType accountType;

    @Column(name = "opening_balance", nullable = false, precision = 19, scale = 2)
    private BigDecimal openingBalance;

    @Version
    private Long version;

    protected Account() {}   // JPA 需要，但不開放給外部使用

    public Account(Long userId, String name, AccountType accountType, BigDecimal openingBalance) {
        this.userId = userId;
        this.name = name;
        this.accountType = accountType;
        this.openingBalance = openingBalance;
    }

    public void update(String name, AccountType accountType) {
        this.name = name;
        this.accountType = accountType;
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public String getName() { return name; }
    public AccountType getAccountType() { return accountType; }
    public BigDecimal getOpeningBalance() { return openingBalance; }
    public Long getVersion() { return version; }
}
```

```java
// account/AccountNotFoundException.java
package com.example.finance.account;

import com.example.finance.common.ResourceNotFoundException;

public class AccountNotFoundException extends ResourceNotFoundException {
    public AccountNotFoundException(Long id) { super("Account", id); }
}
```

```java
// account/AccountRepository.java
package com.example.finance.account;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface AccountRepository extends JpaRepository<Account, Long> {

    List<Account> findByUserIdOrderByIdAsc(Long userId);

    Optional<Account> findByIdAndUserId(Long id, Long userId);
}
```

```java
// account/dto/CreateAccountRequest.java
package com.example.finance.account.dto;

import com.example.finance.account.AccountType;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;

public record CreateAccountRequest(
    @NotBlank @Size(max = 100) String name,
    @NotNull AccountType accountType,
    @NotNull @Digits(integer = 17, fraction = 2) BigDecimal openingBalance
) {}
```

```java
// account/dto/UpdateAccountRequest.java
package com.example.finance.account.dto;

import com.example.finance.account.AccountType;
import jakarta.validation.constraints.*;

public record UpdateAccountRequest(
    @NotBlank @Size(max = 100) String name,
    @NotNull AccountType accountType
) {}
```

```java
// account/dto/AccountResponse.java
package com.example.finance.account.dto;

import com.example.finance.account.Account;
import com.example.finance.account.AccountType;
import java.math.BigDecimal;

public record AccountResponse(
    Long id, String name, AccountType accountType, BigDecimal openingBalance
) {
    public static AccountResponse from(Account a) {
        return new AccountResponse(a.getId(), a.getName(), a.getAccountType(), a.getOpeningBalance());
    }
}
```

```java
// account/AccountService.java
package com.example.finance.account;

import com.example.finance.account.dto.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

@Service
@Transactional(readOnly = true)
public class AccountService {

    private final AccountRepository repository;

    public AccountService(AccountRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public AccountResponse create(Long userId, CreateAccountRequest req) {
        Account saved = repository.save(
            new Account(userId, req.name(), req.accountType(), req.openingBalance()));
        return AccountResponse.from(saved);
    }

    public List<AccountResponse> list(Long userId) {
        return repository.findByUserIdOrderByIdAsc(userId).stream()
            .map(AccountResponse::from).toList();
    }

    public AccountResponse get(Long userId, Long id) {
        return AccountResponse.from(findOwned(userId, id));
    }

    @Transactional
    public AccountResponse update(Long userId, Long id, UpdateAccountRequest req) {
        Account account = findOwned(userId, id);
        account.update(req.name(), req.accountType());
        return AccountResponse.from(account);   // 不用 save()：Dirty Checking
    }

    @Transactional
    public void delete(Long userId, Long id) {
        repository.delete(findOwned(userId, id));
    }

    private Account findOwned(Long userId, Long id) {
        return repository.findByIdAndUserId(id, userId)
            .orElseThrow(() -> new AccountNotFoundException(id));
    }
}
```

```java
// account/AccountController.java（Day 3 版本，使用暫時的 X-User-Id；Day 5 改成 @CurrentUserId）
package com.example.finance.account;

import com.example.finance.account.dto.*;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/v1/accounts")
public class AccountController {

    private static final String USER_HEADER = "X-User-Id";   // Day 5 換成 JWT

    private final AccountService service;

    public AccountController(AccountService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<AccountResponse> create(
            @RequestHeader(USER_HEADER) Long userId,
            @Valid @RequestBody CreateAccountRequest req) {
        AccountResponse created = service.create(userId, req);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
            .path("/{id}").buildAndExpand(created.id()).toUri();
        return ResponseEntity.created(location).body(created);   // 201 + Location
    }

    @GetMapping
    public List<AccountResponse> list(@RequestHeader(USER_HEADER) Long userId) {
        return service.list(userId);
    }

    @GetMapping("/{id}")
    public AccountResponse get(@RequestHeader(USER_HEADER) Long userId, @PathVariable Long id) {
        return service.get(userId, id);
    }

    @PutMapping("/{id}")
    public AccountResponse update(
            @RequestHeader(USER_HEADER) Long userId,
            @PathVariable Long id,
            @Valid @RequestBody UpdateAccountRequest req) {
        return service.update(userId, id, req);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@RequestHeader(USER_HEADER) Long userId, @PathVariable Long id) {
        service.delete(userId, id);
        return ResponseEntity.noContent().build();   // 204
    }
}
```

### 3.3 單元測試

```java
// src/test/.../account/AccountServiceTest.java
package com.example.finance.account;

import com.example.finance.account.dto.AccountResponse;
import com.example.finance.account.dto.CreateAccountRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AccountServiceTest {

    @Mock AccountRepository repository;
    @InjectMocks AccountService service;

    @Test
    void create_savesAccountForGivenUser() {
        when(repository.save(any(Account.class))).thenAnswer(inv -> inv.getArgument(0));

        AccountResponse res = service.create(1L,
            new CreateAccountRequest("薪轉戶", AccountType.BANK, new BigDecimal("1000.00")));

        assertThat(res.name()).isEqualTo("薪轉戶");
        assertThat(res.openingBalance()).isEqualByComparingTo("1000.00");
        verify(repository).save(argThat(a -> a.getUserId().equals(1L)));
    }

    @Test
    void get_accountOfAnotherUser_throwsNotFound() {
        when(repository.findByIdAndUserId(99L, 1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(1L, 99L))
            .isInstanceOf(AccountNotFoundException.class);
    }
}
```

### 3.4 本日核心觀念

| 觀念 | 重點 |
|---|---|
| Spring Data JPA 方法名稱即查詢 | `findByIdAndUserId` 會被解析成 `WHERE id = ? AND user_id = ?` |
| Entity 不是 DTO | Entity 有生命週期且被 Hibernate 追蹤，絕不直接回傳給前端（欄位改名破壞 API、洩漏內部欄位、關聯造成遞迴或效能問題） |
| 用程式碼表達業務規則 | `Account` 沒有 `setBalance`，期初餘額建立後不可改（改了等於竄改歷史）。**可被修改的欄位，就是你承諾要維護的一致性範圍，越小越好** |
| `@Version` 樂觀鎖 | UPDATE 會帶 `WHERE version = ?`，後來的請求更新 0 列，丟出 `ObjectOptimisticLockingFailureException`，轉成 409 |
| IDOR 防護 | 所有查詢都帶 userId；找不到回 **404 而不是 403**，避免洩漏「這個 id 存在但不屬於你」 |
| `@Transactional` 是 AOP 代理 | 同一個類別內 `this.otherMethod()` 呼叫不會經過代理，所以不會有交易效果 |
| 類別預設 `readOnly = true` | 寫入方法再個別標 `@Transactional` 覆蓋，表達意圖也減少讀取開銷 |
| Dirty Checking | 交易內查出的 Entity 被追蹤，修改欄位後 commit 前 Hibernate 比對快照自動產生 UPDATE，所以 `update` 不用呼叫 `save()` |
| 交易邊界放 Service | 一個業務操作可能呼叫多個 Repository，它們必須同成功或同失敗 |
| HTTP 狀態碼語意 | POST 成功 201 + `Location`；DELETE 成功 204；找不到 404；驗證失敗 400；衝突 409 |
| 驗證兩層都要有 | API 邊界用 Bean Validation（好的錯誤訊息），資料庫約束負責資料正確性 |

### 3.5 驗證

Swagger UI：`http://localhost:8080/swagger-ui.html`（Day 5 之前需要手動帶 `X-User-Id`）。
先在資料庫手動建一個使用者：

```sql
INSERT INTO users (email, password_hash) VALUES ('demo@example.com', 'placeholder');
COMMIT;
SELECT id FROM users WHERE email = 'demo@example.com';
```

---

## Day 4：分類、交易、轉帳與 Testcontainers

### 4.1 分類(Category)

```java
// category/CategoryType.java
package com.example.finance.category;

public enum CategoryType { INCOME, EXPENSE }
```

```java
// category/Category.java
package com.example.finance.category;

import jakarta.persistence.*;

@Entity
@Table(name = "categories")
public class Category {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false, length = 100)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "category_type", nullable = false, length = 10)
    private CategoryType categoryType;

    protected Category() {}

    public Category(Long userId, String name, CategoryType categoryType) {
        this.userId = userId;
        this.name = name;
        this.categoryType = categoryType;
    }

    public void rename(String name) {
        this.name = name;
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public String getName() { return name; }
    public CategoryType getCategoryType() { return categoryType; }
}
```

```java
// category/CategoryRepository.java
package com.example.finance.category;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface CategoryRepository extends JpaRepository<Category, Long> {
    List<Category> findByUserIdOrderByIdAsc(Long userId);
    Optional<Category> findByIdAndUserId(Long id, Long userId);
}
```

```java
// category/dto/CreateCategoryRequest.java
package com.example.finance.category.dto;

import com.example.finance.category.CategoryType;
import jakarta.validation.constraints.*;

public record CreateCategoryRequest(
    @NotBlank @Size(max = 100) String name,
    @NotNull CategoryType categoryType) {}
```

```java
// category/dto/UpdateCategoryRequest.java
package com.example.finance.category.dto;

import jakarta.validation.constraints.*;

public record UpdateCategoryRequest(@NotBlank @Size(max = 100) String name) {}
```

```java
// category/dto/CategoryResponse.java
package com.example.finance.category.dto;

import com.example.finance.category.*;

public record CategoryResponse(Long id, String name, CategoryType categoryType) {
    public static CategoryResponse from(Category c) {
        return new CategoryResponse(c.getId(), c.getName(), c.getCategoryType());
    }
}
```

```java
// category/CategoryService.java
package com.example.finance.category;

import com.example.finance.category.dto.*;
import com.example.finance.common.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

@Service
@Transactional(readOnly = true)
public class CategoryService {
    private final CategoryRepository repository;

    public CategoryService(CategoryRepository repository) { this.repository = repository; }

    @Transactional
    public CategoryResponse create(Long userId, CreateCategoryRequest req) {
        return CategoryResponse.from(
            repository.save(new Category(userId, req.name(), req.categoryType())));
    }

    public List<CategoryResponse> list(Long userId) {
        return repository.findByUserIdOrderByIdAsc(userId).stream()
            .map(CategoryResponse::from).toList();
    }

    @Transactional
    public CategoryResponse update(Long userId, Long id, UpdateCategoryRequest req) {
        Category category = findOwned(userId, id);
        category.rename(req.name());      // Dirty Checking，不需要 save()
        repository.flush();               // 讓唯一約束衝突在這裡就暴露，而不是等到 commit
        return CategoryResponse.from(category);
    }

    @Transactional
    public void delete(Long userId, Long id) {
        repository.delete(findOwned(userId, id));
        repository.flush();               // 若分類已被交易引用，這裡就會丟出例外
    }

    private Category findOwned(Long userId, Long id) {
        return repository.findByIdAndUserId(id, userId)
            .orElseThrow(() -> new ResourceNotFoundException("Category", id));
    }
}
```

```java
// category/CategoryController.java（Day 4 版本；Day 5 把 @RequestHeader 換成 @CurrentUserId）
package com.example.finance.category;

import com.example.finance.category.dto.*;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import java.util.List;

@RestController
@RequestMapping("/api/v1/categories")
public class CategoryController {
    private final CategoryService service;

    public CategoryController(CategoryService service) { this.service = service; }

    @PostMapping
    public ResponseEntity<CategoryResponse> create(
            @RequestHeader("X-User-Id") Long userId,
            @Valid @RequestBody CreateCategoryRequest req) {
        CategoryResponse created = service.create(userId, req);
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequest()
            .path("/{id}").buildAndExpand(created.id()).toUri()).body(created);
    }

    @GetMapping
    public List<CategoryResponse> list(@RequestHeader("X-User-Id") Long userId) {
        return service.list(userId);
    }

    @PutMapping("/{id}")
    public CategoryResponse update(
            @RequestHeader("X-User-Id") Long userId,
            @PathVariable Long id,
            @Valid @RequestBody UpdateCategoryRequest req) {
        return service.update(userId, id, req);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(
            @RequestHeader("X-User-Id") Long userId,
            @PathVariable Long id) {
        service.delete(userId, id);
        return ResponseEntity.noContent().build();   // 204
    }
}
```

設計重點：
- **更新只允許改名稱，不能改 `categoryType`**：若「餐飲」是 EXPENSE 且已有 100 筆支出，改成 INCOME 就違反「分類類型必須與交易類型一致」的規則。
- **刪除被交易引用的分類**：`transactions.category_id` 有外鍵，Oracle 拒絕（`ORA-02292`）→ `DataIntegrityViolationException` → 409。不需要自己寫「有沒有交易在用」的檢查，資料庫外鍵就是最可靠的守門員。
- `flush()` 的用途：JPA 預設把 SQL 延遲到 commit 才執行（方法跑完才炸）。`flush()` 讓錯誤在方法內立刻暴露，行為更好預測也更好測試。

### 4.2 交易(Transaction)

> ⚠️ 你的類別叫 `Transaction`，IDE 可能自動 import `org.hibernate.Transaction` 或 `jakarta.transaction.Transaction`，要確認用的是自己套件裡的那個。

```java
// transaction/TxnType.java
package com.example.finance.transaction;

public enum TxnType { INCOME, EXPENSE, TRANSFER }
```

```java
// transaction/Transaction.java
package com.example.finance.transaction;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "transactions")
public class Transaction {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Column(name = "category_id")
    private Long categoryId;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;   // 帶正負號：收入 +、支出 -

    @Enumerated(EnumType.STRING)
    @Column(name = "txn_type", nullable = false, length = 10)
    private TxnType txnType;

    @Column(name = "txn_date", nullable = false)
    private LocalDate txnDate;

    @Column(length = 255)
    private String description;

    @Column(name = "transfer_group_id", length = 36)
    private String transferGroupId;

    protected Transaction() {}

    public Transaction(Long accountId, Long categoryId, BigDecimal amount, TxnType txnType,
                       LocalDate txnDate, String description, String transferGroupId) {
        this.accountId = accountId;
        this.categoryId = categoryId;
        this.amount = amount;
        this.txnType = txnType;
        this.txnDate = txnDate;
        this.description = description;
        this.transferGroupId = transferGroupId;
    }

    public Long getId() { return id; }
    public Long getAccountId() { return accountId; }
    public Long getCategoryId() { return categoryId; }
    public BigDecimal getAmount() { return amount; }
    public TxnType getTxnType() { return txnType; }
    public LocalDate getTxnDate() { return txnDate; }
    public String getDescription() { return description; }
    public String getTransferGroupId() { return transferGroupId; }
}
```

刻意沒有映射 `import_hash` 和 `created_at`：它們由資料庫管理（預設值或之後 CSV 匯入才用），JPA 新增時不寫入這兩欄，Oracle 預設值自動生效。

```java
// transaction/TransactionRepository.java
package com.example.finance.transaction;

import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.math.BigDecimal;
import java.util.List;

public interface TransactionRepository
        extends JpaRepository<Transaction, Long>, JpaSpecificationExecutor<Transaction> {

    List<Transaction> findByTransferGroupId(String transferGroupId);

    @Query("select sum(t.amount) from Transaction t where t.accountId = :accountId")
    BigDecimal sumByAccountId(@Param("accountId") Long accountId);
}
```

```java
// transaction/dto/CreateTransactionRequest.java
package com.example.finance.transaction.dto;

import com.example.finance.transaction.TxnType;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;

public record CreateTransactionRequest(
    @NotNull Long accountId,
    Long categoryId,
    @NotNull TxnType txnType,                       // 只接受 INCOME / EXPENSE
    @NotNull @Positive @Digits(integer = 17, fraction = 2) BigDecimal amount,
    @NotNull LocalDate txnDate,
    @Size(max = 255) String description) {}
```

```java
// transaction/dto/CreateTransferRequest.java
package com.example.finance.transaction.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;

public record CreateTransferRequest(
    @NotNull Long fromAccountId,
    @NotNull Long toAccountId,
    @NotNull @Positive @Digits(integer = 17, fraction = 2) BigDecimal amount,
    @NotNull LocalDate txnDate,
    @Size(max = 255) String description) {}
```

```java
// transaction/dto/TransactionResponse.java
package com.example.finance.transaction.dto;

import com.example.finance.transaction.*;
import java.math.BigDecimal;
import java.time.LocalDate;

public record TransactionResponse(Long id, Long accountId, Long categoryId, BigDecimal amount,
                                  TxnType txnType, LocalDate txnDate, String description,
                                  String transferGroupId) {
    public static TransactionResponse from(Transaction t) {
        return new TransactionResponse(t.getId(), t.getAccountId(), t.getCategoryId(), t.getAmount(),
            t.getTxnType(), t.getTxnDate(), t.getDescription(), t.getTransferGroupId());
    }
}
```

```java
// transaction/dto/BalanceResponse.java
package com.example.finance.transaction.dto;

import java.math.BigDecimal;

public record BalanceResponse(Long accountId, BigDecimal openingBalance, BigDecimal currentBalance) {}
```

```java
// transaction/TransactionService.java
package com.example.finance.transaction;

import com.example.finance.account.*;
import com.example.finance.category.*;
import com.example.finance.common.*;
import com.example.finance.transaction.dto.*;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class TransactionService {

    private static final int MAX_PAGE_SIZE = 100;

    private final TransactionRepository txRepo;
    private final AccountRepository accountRepo;
    private final CategoryRepository categoryRepo;

    public TransactionService(TransactionRepository txRepo, AccountRepository accountRepo,
                              CategoryRepository categoryRepo) {
        this.txRepo = txRepo;
        this.accountRepo = accountRepo;
        this.categoryRepo = categoryRepo;
    }

    @Transactional
    public TransactionResponse create(Long userId, CreateTransactionRequest req) {
        if (req.txnType() == TxnType.TRANSFER) {
            throw new BusinessRuleException("Use POST /api/v1/transfers for transfers");
        }
        Account account = ownedAccount(userId, req.accountId());

        if (req.categoryId() != null) {
            Category category = categoryRepo.findByIdAndUserId(req.categoryId(), userId)
                .orElseThrow(() -> new ResourceNotFoundException("Category", req.categoryId()));
            if (!category.getCategoryType().name().equals(req.txnType().name())) {
                throw new BusinessRuleException(
                    "Category type " + category.getCategoryType() + " does not match " + req.txnType());
            }
        }

        BigDecimal signed = req.txnType() == TxnType.EXPENSE ? req.amount().negate() : req.amount();
        Transaction saved = txRepo.save(new Transaction(account.getId(), req.categoryId(), signed,
            req.txnType(), req.txnDate(), req.description(), null));
        return TransactionResponse.from(saved);
    }

    @Transactional
    public List<TransactionResponse> transfer(Long userId, CreateTransferRequest req) {
        if (req.fromAccountId().equals(req.toAccountId())) {
            throw new BusinessRuleException("Source and destination accounts must differ");
        }
        Account from = ownedAccount(userId, req.fromAccountId());
        Account to = ownedAccount(userId, req.toAccountId());

        String groupId = UUID.randomUUID().toString();
        Transaction out = txRepo.save(new Transaction(from.getId(), null, req.amount().negate(),
            TxnType.TRANSFER, req.txnDate(), req.description(), groupId));
        Transaction in = txRepo.save(new Transaction(to.getId(), null, req.amount(),
            TxnType.TRANSFER, req.txnDate(), req.description(), groupId));
        return List.of(TransactionResponse.from(out), TransactionResponse.from(in));
    }

    public PageResponse<TransactionResponse> search(Long userId, Long accountId, Long categoryId,
                                                    LocalDate from, LocalDate to, int page, int size) {
        List<Long> ownedIds = accountRepo.findByUserIdOrderByIdAsc(userId).stream()
            .map(Account::getId).toList();
        if (accountId != null && !ownedIds.contains(accountId)) {
            throw new AccountNotFoundException(accountId);
        }
        List<Long> scope = accountId != null ? List.of(accountId) : ownedIds;
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        int safePage = Math.max(page, 0);
        if (scope.isEmpty()) {
            return new PageResponse<>(List.of(), safePage, safeSize, 0, 0);
        }

        Specification<Transaction> spec = (root, q, cb) -> root.get("accountId").in(scope);
        if (categoryId != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("categoryId"), categoryId));
        }
        if (from != null) {
            spec = spec.and((root, q, cb) -> cb.greaterThanOrEqualTo(root.<LocalDate>get("txnDate"), from));
        }
        if (to != null) {
            spec = spec.and((root, q, cb) -> cb.lessThanOrEqualTo(root.<LocalDate>get("txnDate"), to));
        }

        Pageable pageable = PageRequest.of(safePage, safeSize,
            Sort.by(Sort.Order.desc("txnDate"), Sort.Order.desc("id")));
        Page<Transaction> result = txRepo.findAll(spec, pageable);

        return new PageResponse<>(result.getContent().stream().map(TransactionResponse::from).toList(),
            result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
    }

    @Transactional
    public void delete(Long userId, Long id) {
        Transaction t = txRepo.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("Transaction", id));
        accountRepo.findByIdAndUserId(t.getAccountId(), userId)
            .orElseThrow(() -> new ResourceNotFoundException("Transaction", id));

        if (t.getTransferGroupId() != null) {
            txRepo.deleteAll(txRepo.findByTransferGroupId(t.getTransferGroupId()));  // 轉帳兩列一起刪
        } else {
            txRepo.delete(t);
        }
    }

    public BalanceResponse balance(Long userId, Long accountId) {
        Account account = ownedAccount(userId, accountId);
        BigDecimal sum = txRepo.sumByAccountId(accountId);
        BigDecimal opening = account.getOpeningBalance();
        return new BalanceResponse(accountId, opening, opening.add(sum == null ? BigDecimal.ZERO : sum));
    }

    private Account ownedAccount(Long userId, Long accountId) {
        return accountRepo.findByIdAndUserId(accountId, userId)
            .orElseThrow(() -> new AccountNotFoundException(accountId));
    }
}
```

```java
// transaction/TransactionController.java（Day 4 版本；Day 5 把 USER_HEADER 換成 @CurrentUserId）
package com.example.finance.transaction;

import com.example.finance.common.PageResponse;
import com.example.finance.transaction.dto.*;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class TransactionController {

    private static final String USER_HEADER = "X-User-Id";   // Day 5 換成 JWT

    private final TransactionService service;

    public TransactionController(TransactionService service) { this.service = service; }

    @PostMapping("/transactions")
    public ResponseEntity<TransactionResponse> create(
            @RequestHeader(USER_HEADER) Long userId,
            @Valid @RequestBody CreateTransactionRequest req) {
        TransactionResponse created = service.create(userId, req);
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequest()
            .path("/{id}").buildAndExpand(created.id()).toUri()).body(created);
    }

    @PostMapping("/transfers")
    public ResponseEntity<List<TransactionResponse>> transfer(
            @RequestHeader(USER_HEADER) Long userId,
            @Valid @RequestBody CreateTransferRequest req) {
        return ResponseEntity.status(201).body(service.transfer(userId, req));
    }

    @GetMapping("/transactions")
    public PageResponse<TransactionResponse> search(
            @RequestHeader(USER_HEADER) Long userId,
            @RequestParam(required = false) Long accountId,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.search(userId, accountId, categoryId, from, to, page, size);
    }

    @DeleteMapping("/transactions/{id}")
    public ResponseEntity<Void> delete(@RequestHeader(USER_HEADER) Long userId, @PathVariable Long id) {
        service.delete(userId, id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/accounts/{accountId}/balance")
    public BalanceResponse balance(@RequestHeader(USER_HEADER) Long userId, @PathVariable Long accountId) {
        return service.balance(userId, accountId);
    }
}
```

### 4.3 本日核心觀念

1. **轉帳的原子性(Atomicity)**：`transfer()` 的兩次 `save` 在同一個資料庫交易內，要嘛兩列都寫入，要嘛都不寫。**Spring 預設只對 RuntimeException（和 Error）rollback，checked exception 不會**；要的話寫 `@Transactional(rollbackFor = Exception.class)`。所有檢查都在寫入前完成：先驗證、再寫入。
2. **`create` 擋掉 TRANSFER**：轉帳必須成對產生，允許單筆 TRANSFER 會產生孤兒資料破壞帳務一致性。用 API 設計保護資料的不變量(invariant)。
3. **Specification 動態查詢**：條件有的有、有的沒有，不為每種組合寫一個方法，逐一疊加條件即可。比 JPQL 的 `(:x is null or ...)` 更可靠。
4. **查詢範圍先收斂**：先取得使用者自己的帳戶 id 清單，即使亂傳 `accountId` 也查不到別人的資料（IDOR 防護）。簡化做法，代價是多一次查詢。
5. **分頁**：`Page` 會執行兩條 SQL（取資料 + `COUNT(*)`）。限制 `size` 最大 100。深分頁（`OFFSET` 很大）會變慢，大型系統改用 keyset 分頁。回傳自己定義的 `PageResponse`，不直接回傳 Spring 的 `Page`（其 JSON 結構是實作細節，不是穩定契約）。
6. **排序加 `id` 作次要條件**：只用日期排序，同一天多筆時分頁可能重複或遺漏。
7. **套件依賴方向**：`transaction` 依賴 `account`、`category`，反向不成立。雙向（循環）依賴是架構腐化的開始，所以餘額 API 放在 `transaction` 套件。
8. **JPQL**：對 Entity 而不是資料表寫查詢；沒有資料時 `sum` 回傳 `null`，Service 要處理。

### 4.4 Testcontainers 整合測試

單元測試把資料庫換成假物件，抓不到：Entity 與資料表是否對得上、JPQL 翻成的 SQL 是否正確、Oracle 特有行為（例如前面的 NULL 唯一約束、外鍵擋刪除）。整合測試用拋棄式的真實 Oracle 補上這塊。

```java
// src/test/java/com/example/finance/TestcontainersConfiguration.java
package com.example.finance;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.oracle.OracleContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;

@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    OracleContainer oracleContainer() {
        return new OracleContainer(DockerImageName.parse("gvenzl/oracle-free:23-slim-faststart"))
            .withStartupTimeout(Duration.ofMinutes(3));
    }
}
```

`@ServiceConnection` 讓 Spring Boot 自動把資料來源指向容器（隨機埠與帳密），覆蓋 `application.yml`。`faststart` 版本資料庫已預先初始化，啟動快，適合拋棄式測試。

```java
// src/test/java/com/example/finance/transaction/TransactionServiceIntegrationTest.java
package com.example.finance.transaction;

import com.example.finance.TestcontainersConfiguration;
import com.example.finance.account.*;
import com.example.finance.account.dto.CreateAccountRequest;
import com.example.finance.category.CategoryService;
import com.example.finance.category.CategoryType;
import com.example.finance.category.dto.CreateCategoryRequest;
import com.example.finance.common.PageResponse;
import com.example.finance.transaction.dto.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class TransactionServiceIntegrationTest {

    @Autowired TransactionService txService;
    @Autowired AccountService accountService;
    @Autowired CategoryService categoryService;
    @Autowired JdbcTemplate jdbc;

    Long userId;
    Long otherUserId;

    @BeforeEach
    void cleanDatabase() {
        for (String table : List.of("transactions", "budgets", "recurring_rules",
                                    "categories", "accounts", "users")) {
            jdbc.update("DELETE FROM " + table);     // 依外鍵順序，子表先刪
        }
        userId = createUser("a@test.com");
        otherUserId = createUser("b@test.com");
    }

    @Test
    void balance_isOpeningPlusSignedTransactions() {
        Long acc = newAccount(userId, "Bank", "1000.00");
        txService.create(userId, income(acc, "500.00", LocalDate.of(2026, 11, 1)));
        txService.create(userId, expense(acc, "200.00", LocalDate.of(2026, 11, 2)));   // 同帳戶第二筆，驗證 V2 修正

        assertThat(txService.balance(userId, acc).currentBalance()).isEqualByComparingTo("1300.00");
    }

    @Test
    void transfer_movesMoneyAndCreatesTwoLinkedRows() {
        Long a = newAccount(userId, "A", "1000.00");
        Long b = newAccount(userId, "B", "0.00");

        List<TransactionResponse> rows = txService.transfer(userId,
            new CreateTransferRequest(a, b, new BigDecimal("300.00"), LocalDate.of(2026, 11, 3), "move"));

        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).transferGroupId()).isEqualTo(rows.get(1).transferGroupId());
        assertThat(txService.balance(userId, a).currentBalance()).isEqualByComparingTo("700.00");
        assertThat(txService.balance(userId, b).currentBalance()).isEqualByComparingTo("300.00");
    }

    @Test
    void transfer_toSomeoneElsesAccount_isRejectedAndNothingPersisted() {
        Long mine = newAccount(userId, "Mine", "1000.00");
        Long theirs = newAccount(otherUserId, "Theirs", "0.00");

        assertThatThrownBy(() -> txService.transfer(userId,
            new CreateTransferRequest(mine, theirs, new BigDecimal("100.00"), LocalDate.of(2026, 11, 3), null)))
            .isInstanceOf(AccountNotFoundException.class);

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM transactions", Integer.class)).isZero();
    }

    @Test
    void deleteTransfer_removesBothRows() {
        Long a = newAccount(userId, "A", "1000.00");
        Long b = newAccount(userId, "B", "0.00");
        List<TransactionResponse> rows = txService.transfer(userId,
            new CreateTransferRequest(a, b, new BigDecimal("300.00"), LocalDate.of(2026, 11, 3), null));

        txService.delete(userId, rows.get(0).id());

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM transactions", Integer.class)).isZero();
    }

    @Test
    void search_paginatesAndSortsNewestFirst() {
        Long acc = newAccount(userId, "Bank", "0.00");
        for (int day = 1; day <= 5; day++) {
            txService.create(userId, income(acc, "10.00", LocalDate.of(2026, 11, day)));
        }

        PageResponse<TransactionResponse> page =
            txService.search(userId, acc, null, null, null, 0, 2);

        assertThat(page.totalElements()).isEqualTo(5);
        assertThat(page.totalPages()).isEqualTo(3);
        assertThat(page.content()).hasSize(2);
        assertThat(page.content().get(0).txnDate()).isEqualTo(LocalDate.of(2026, 11, 5));
    }

    @Test
    void deleteCategory_stillReferencedByTransaction_isRejected() {
        Long acc = newAccount(userId, "Bank", "0.00");
        Long catId = categoryService.create(userId,
            new CreateCategoryRequest("餐飲", CategoryType.EXPENSE)).id();
        txService.create(userId, new CreateTransactionRequest(
            acc, catId, TxnType.EXPENSE, new BigDecimal("50.00"), LocalDate.of(2026, 11, 1), null));

        assertThatThrownBy(() -> categoryService.delete(userId, catId))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    // ---------- helpers ----------
    private Long createUser(String email) {
        jdbc.update("INSERT INTO users (email, password_hash) VALUES (?, 'x')", email);
        return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
    }

    private Long newAccount(Long uid, String name, String opening) {
        return accountService.create(uid,
            new CreateAccountRequest(name, AccountType.BANK, new BigDecimal(opening))).id();
    }

    private CreateTransactionRequest income(Long acc, String amount, LocalDate date) {
        return new CreateTransactionRequest(acc, null, TxnType.INCOME, new BigDecimal(amount), date, null);
    }

    private CreateTransactionRequest expense(Long acc, String amount, LocalDate date) {
        return new CreateTransactionRequest(acc, null, TxnType.EXPENSE, new BigDecimal(amount), date, null);
    }
}
```

測試設計重點：
- 檔名要以 `Test` 結尾，Maven 預設才會執行（用 `IT` 結尾需額外設定 failsafe）。
- **刻意不用 `@Transactional` 包住測試**：要測的就是真實的 commit 行為，所以改成每個測試前手動清空資料。
- 測試名稱描述**行為**，失敗時一眼就知道哪個業務規則壞了。
- 多個整合測試類別共用同一份 `TestcontainersConfiguration` 時，Spring 會重複使用同一個啟動好的容器（測試快取）。
- 重構練習：把「清理資料庫」抽成共用的測試基底類別。

---

## Day 5：註冊、登入與 JWT

### 5.1 整體設計

```
 註冊 ──► POST /auth/register ──► 密碼用 BCrypt 雜湊後存進 users
 登入 ──► POST /auth/login    ──► 驗證密碼 ──► 簽發 JWT（sub = 使用者 id）
 之後 ──► 任何 API，帶 Authorization: Bearer <token>
          └► Spring Security 驗證簽章與到期時間 ──► 取出使用者 id 交給 Controller
```

- **認證(Authentication)**：你是誰？（登入）；**授權(Authorization)**：你能做什麼？（我們用 `findByIdAndUserId` 做資料層級授權）
- 使用 Spring Security 內建的 Resource Server 功能（底層 Nimbus 函式庫），不手寫 Filter。認證程式碼寫錯就是資安漏洞，用官方維護的實作比自己寫安全。

### 5.2 S1：JWT 設定與簽發

```java
// security/JwtProperties.java
package com.example.finance.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.jwt")
public record JwtProperties(String secret, long accessTokenMinutes) {}
```

```java
// security/JwtConfig.java
package com.example.finance.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;

@Configuration
@EnableConfigurationProperties(JwtProperties.class)
public class JwtConfig {

    // 注意：Spring Security 會把 iss 宣告轉成 URL，所以簽發者必須是網址格式
    // （不需要真的存在，只是識別字串）
    public static final String ISSUER = "https://finance-assistant.local";

    @Bean
    public JwtEncoder jwtEncoder(JwtProperties props) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(secretKey(props)));
    }

    @Bean
    public JwtDecoder jwtDecoder(JwtProperties props) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(secretKey(props))
            .macAlgorithm(MacAlgorithm.HS256)
            .build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(ISSUER));  // 驗到期時間 + 簽發者
        return decoder;
    }

    private static SecretKey secretKey(JwtProperties props) {
        byte[] bytes = props.secret().getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("app.jwt.secret must be at least 32 bytes for HS256");
        }
        return new SecretKeySpec(bytes, "HmacSHA256");
    }
}
```

```java
// security/TokenResponse.java
package com.example.finance.security;

public record TokenResponse(String accessToken, String tokenType, long expiresInSeconds) {}
```

```java
// security/JwtService.java
package com.example.finance.security;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;

@Service
public class JwtService {

    private final JwtEncoder encoder;
    private final JwtProperties props;

    public JwtService(JwtEncoder encoder, JwtProperties props) {
        this.encoder = encoder;
        this.props = props;
    }

    public TokenResponse issue(Long userId) {
        Instant now = Instant.now();
        Instant expiresAt = now.plus(Duration.ofMinutes(props.accessTokenMinutes()));

        JwtClaimsSet claims = JwtClaimsSet.builder()
            .issuer(JwtConfig.ISSUER)
            .subject(String.valueOf(userId))
            .issuedAt(now)
            .expiresAt(expiresAt)
            .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();

        String token = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new TokenResponse(token, "Bearer", Duration.between(now, expiresAt).toSeconds());
    }
}
```

```java
// src/test/java/com/example/finance/security/JwtServiceTest.java
package com.example.finance.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import static org.assertj.core.api.Assertions.*;

class JwtServiceTest {

    private final JwtProperties props =
        new JwtProperties("0123456789-0123456789-0123456789-01", 30);
    private final JwtConfig config = new JwtConfig();
    private final JwtService service = new JwtService(config.jwtEncoder(props), props);
    private final JwtDecoder decoder = config.jwtDecoder(props);

    @Test
    void issuedToken_canBeDecoded_andCarriesUserId() {
        TokenResponse token = service.issue(42L);

        Jwt jwt = decoder.decode(token.accessToken());

        assertThat(jwt.getSubject()).isEqualTo("42");
        assertThat(jwt.getIssuer().toString()).isEqualTo(JwtConfig.ISSUER);
        assertThat(token.tokenType()).isEqualTo("Bearer");
    }

    @Test
    void tamperedToken_isRejected() {
        String token = service.issue(42L).accessToken();
        String tampered = token.substring(0, token.length() - 3) + "xyz";

        assertThatThrownBy(() -> decoder.decode(tampered)).isInstanceOf(JwtException.class);
    }

    @Test
    void tokenSignedWithAnotherSecret_isRejected() {
        JwtProperties otherProps = new JwtProperties("another-secret-another-secret-another-secret", 30);
        String foreign = new JwtService(config.jwtEncoder(otherProps), otherProps).issue(42L).accessToken();

        assertThatThrownBy(() -> decoder.decode(foreign)).isInstanceOf(JwtException.class);
    }
}
```

JWT 核心觀念：
- 結構 `header.payload.signature`。**前兩段只是 Base64 編碼，不是加密**，任何人都讀得到，payload 絕不能放密碼或敏感資料。簽章的作用是防偽造，不是保密。
- **HS256（對稱式）**：簽發與驗證用同一把密鑰，適合單一服務；**RS256（非對稱式）**：私鑰簽發、公鑰驗證，適合多服務都要驗證 token 的架構。
- **優點**：伺服器不存 session（stateless），容易水平擴展。**缺點**：簽發出去的 token 到期前無法主動撤銷。所以 access token 要短效期（30 分鐘），正式產品通常搭配 refresh token（本專案放 Roadmap）。
- 密鑰至少 32 位元組；預設值只給本機開發；正式環境用環境變數 `JWT_SECRET`，**絕不 commit 真實密鑰**，外洩等於任何人都能偽造任何使用者的 token。
- 簽發者必須是網址格式，否則解碼時會出現 `Unable to convert claim 'iss' ... to URL`。這個錯在簽發時不會發生，只有解碼時才會爆，所以單元測試很重要。

### 5.3 S2：使用者、註冊、登入

```java
// user/User.java
package com.example.finance.user;

import jakarta.persistence.*;

@Entity
@Table(name = "users")
public class User {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 255)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    protected User() {}

    public User(String email, String passwordHash) {
        this.email = email;
        this.passwordHash = passwordHash;
    }

    public Long getId() { return id; }
    public String getEmail() { return email; }
    public String getPasswordHash() { return passwordHash; }
}
```

> ⚠️ 不要 import 到 `org.springframework.security.core.userdetails.User`。

```java
// user/UserRepository.java
package com.example.finance.user;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    boolean existsByEmail(String email);
    Optional<User> findByEmail(String email);
}
```

```java
// auth/dto/RegisterRequest.java
package com.example.finance.auth.dto;

import jakarta.validation.constraints.*;

public record RegisterRequest(
    @NotBlank @Email @Size(max = 255) String email,
    @NotBlank @Size(min = 8, max = 72) String password) {}
```

```java
// auth/dto/LoginRequest.java
package com.example.finance.auth.dto;

import jakarta.validation.constraints.NotBlank;

public record LoginRequest(@NotBlank String email, @NotBlank String password) {}
```

```java
// auth/dto/UserResponse.java
package com.example.finance.auth.dto;

public record UserResponse(Long id, String email) {}
```

```java
// auth/AuthService.java
package com.example.finance.auth;

import com.example.finance.auth.dto.*;
import com.example.finance.common.*;
import com.example.finance.security.JwtService;
import com.example.finance.security.TokenResponse;
import com.example.finance.user.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Optional;

@Service
@Transactional(readOnly = true)
public class AuthService {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final String dummyHash;   // 讓「查無此人」也花同樣的比對時間

    public AuthService(UserRepository users, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.dummyHash = passwordEncoder.encode("not-a-real-password");
    }

    @Transactional
    public UserResponse register(RegisterRequest req) {
        String email = normalize(req.email());
        if (users.existsByEmail(email)) {
            throw new ConflictException("Email already registered");
        }
        User saved = users.save(new User(email, passwordEncoder.encode(req.password())));
        return new UserResponse(saved.getId(), saved.getEmail());
    }

    public TokenResponse login(LoginRequest req) {
        Optional<User> user = users.findByEmail(normalize(req.email()));
        String hash = user.map(User::getPasswordHash).orElse(dummyHash);
        boolean passwordMatches = passwordEncoder.matches(req.password(), hash);

        if (user.isEmpty() || !passwordMatches) {
            throw new AuthenticationFailedException();   // 不區分「沒這個帳號」與「密碼錯」
        }
        return jwtService.issue(user.get().getId());
    }

    public UserResponse me(Long userId) {
        User user = users.findById(userId)
            .orElseThrow(() -> new ResourceNotFoundException("User", userId));
        return new UserResponse(user.getId(), user.getEmail());
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
```

```java
// auth/AuthController.java
package com.example.finance.auth;

import com.example.finance.auth.dto.*;
import com.example.finance.security.CurrentUserId;
import com.example.finance.security.TokenResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) { this.authService = authService; }

    @PostMapping("/auth/register")
    public ResponseEntity<UserResponse> register(@Valid @RequestBody RegisterRequest req) {
        return ResponseEntity.status(201).body(authService.register(req));
    }

    @PostMapping("/auth/login")
    public TokenResponse login(@Valid @RequestBody LoginRequest req) {
        return authService.login(req);
    }

    @GetMapping("/me")
    public UserResponse me(@CurrentUserId Long userId) {
        return authService.me(userId);
    }
}
```

> 做 S2 時若還沒建立 `@CurrentUserId`（S3 才建），先把 `/me` 暫時註解掉，S3 再打開。

```java
// security/SecurityConfig.java
package com.example.finance.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/api/v1/auth/**").permitAll()
                .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                .requestMatchers("/actuator/health").permitAll()
                .requestMatchers("/error").permitAll()
                .anyRequest().authenticated())
            .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()));
        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
```

安全設計重點：

| 設計 | 理由 |
|---|---|
| 密碼用 BCrypt | 單向雜湊，連自己都還原不出；故意設計得很慢並自動加隨機鹽(salt)：同密碼雜湊結果也不同（防彩虹表），暴力破解成本高。SHA-256 這類快速雜湊一秒能算幾十億次，不適合存密碼 |
| 密碼 `max = 72` | BCrypt 只處理前 72 位元組 |
| 登入失敗訊息統一 | 區分「帳號不存在」與「密碼錯誤」會讓攻擊者探測哪些 email 已註冊（帳號列舉攻擊） |
| 查無此人仍做假的比對(`dummyHash`) | 否則回應時間差異會洩漏帳號是否存在（計時攻擊） |
| Email 統一轉小寫 | 否則 `A@x.com` 與 `a@x.com` 會是兩個帳號（進階：資料庫加 `LOWER(email)` 函數索引） |
| 回傳 `UserResponse` | 絕不能讓 `passwordHash` 出現在任何 API 回應 |
| `csrf.disable()` | CSRF 利用瀏覽器自動帶 cookie；我們的 token 在標頭由客戶端主動帶上，不適用。若將來改放 cookie 要重新評估 |
| `STATELESS` | 不建立 HttpSession，每個請求靠 token 證明身分 |
| `anyRequest().authenticated()` | **預設拒絕(deny by default)**，新增 API 忘了設定也是被保護的 |
| `/error` 要 `permitAll` | 錯誤發生時 Spring Boot 會內部轉發到 `/error`，這個轉發也會過安全檢查；不開放的話，註冊時送壞掉的 JSON 會從 400 變成 401 |
| 不要記錄請求物件 | `record` 自動產生的 `toString` 會包含密碼 |

驗證 S2：Swagger 註冊 → 重複註冊回 409 → 登入拿 token → 錯誤密碼與不存在的帳號回同樣的 401 → 資料庫 `password_hash` 是 `$2a$` 開頭的亂碼。

### 5.4 S3：用登入身分取代 `X-User-Id`

```java
// security/CurrentUserId.java
package com.example.finance.security;

import io.swagger.v3.oas.annotations.Parameter;
import org.springframework.security.core.annotation.AuthenticationPrincipal;

import java.lang.annotation.*;

@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Parameter(hidden = true)   // 不要出現在 Swagger 的參數欄位
@AuthenticationPrincipal(expression = "T(java.lang.Long).valueOf(subject)")
public @interface CurrentUserId {}
```

通過驗證後，Spring Security 把解碼出的 `Jwt` 放進 `SecurityContext`，`@AuthenticationPrincipal` 把它注入 Controller 參數，SpEL 運算式取出 `subject` 轉成 `Long`。**Service 與 Repository 完全不用動**，只改 Controller 的參數宣告，這就是分層架構的價值。

修改 `AccountController`、`CategoryController`、`TransactionController`：

| 原本 | 改成 |
|---|---|
| `@RequestHeader("X-User-Id") Long userId` | `@CurrentUserId Long userId` |
| `@RequestHeader(USER_HEADER) Long userId` | `@CurrentUserId Long userId` |
| `private static final String USER_HEADER = ...` | 刪除 |
| （新增 import） | `import com.example.finance.security.CurrentUserId;` |

```java
// security/OpenApiConfig.java
package com.example.finance.security;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI openAPI() {
        return new OpenAPI()
            .info(new Info().title("Personal Finance Assistant API").version("v1"))
            .components(new Components().addSecuritySchemes("bearerAuth",
                new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
            .addSecurityItem(new SecurityRequirement().addList("bearerAuth"));
    }
}
```

端對端驗證：
1. Swagger：`register` → `login` → 複製 `accessToken`（不含引號）
2. 右上角 **Authorize** → 貼上 token（不用自己加 `Bearer `）
3. `GET /api/v1/me` 回傳你的 id 與 email
4. 建立帳戶、分類、交易、轉帳，不再需要 `X-User-Id`
5. Logout 後呼叫任何 API → 401
6. 註冊第二個使用者，用它的 token 讀第一個使用者的帳戶 → 404

> 舊的測試使用者（密碼 `placeholder`）無法登入，改用新註冊的帳號重建資料，或 `docker compose down -v` 整個重置。

### 5.5 S4：認證整合測試

```java
// src/test/java/com/example/finance/auth/AuthServiceIntegrationTest.java
package com.example.finance.auth;

import com.example.finance.TestcontainersConfiguration;
import com.example.finance.auth.dto.*;
import com.example.finance.common.*;
import com.example.finance.security.TokenResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AuthServiceIntegrationTest {

    @Autowired AuthService authService;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void cleanDatabase() {
        for (String table : List.of("transactions", "budgets", "recurring_rules",
                                    "categories", "accounts", "users")) {
            jdbc.update("DELETE FROM " + table);
        }
    }

    @Test
    void register_thenLogin_returnsToken() {
        authService.register(new RegisterRequest("Me@Example.com", "password123"));

        TokenResponse token = authService.login(new LoginRequest("me@example.com", "password123"));

        assertThat(token.accessToken()).isNotBlank();
    }

    @Test
    void register_storesBcryptHash_notPlainPassword() {
        authService.register(new RegisterRequest("me@example.com", "password123"));

        String stored = jdbc.queryForObject(
            "SELECT password_hash FROM users WHERE email = ?", String.class, "me@example.com");

        assertThat(stored).startsWith("$2").isNotEqualTo("password123");
    }

    @Test
    void register_duplicateEmail_isRejected_evenWithDifferentCase() {
        authService.register(new RegisterRequest("me@example.com", "password123"));

        assertThatThrownBy(() -> authService.register(new RegisterRequest("ME@example.com", "password456")))
            .isInstanceOf(ConflictException.class);
    }

    @Test
    void login_withWrongPassword_orUnknownEmail_failsTheSameWay() {
        authService.register(new RegisterRequest("me@example.com", "password123"));

        assertThatThrownBy(() -> authService.login(new LoginRequest("me@example.com", "wrong-password")))
            .isInstanceOf(AuthenticationFailedException.class);
        assertThatThrownBy(() -> authService.login(new LoginRequest("nobody@example.com", "password123")))
            .isInstanceOf(AuthenticationFailedException.class);
    }
}
```

---

## 附錄 A：常見錯誤速查

| 症狀 | 原因與解法 |
|---|---|
| `ORA-12514` / `ORA-12541` | 資料庫還沒 ready（等 `docker compose ps` 變 healthy），或連線字串用了 SID 而不是 `FREEPDB1` |
| `ORA-01017 invalid username/password` | `.env` 與 `application.yml` 帳密不一致；改過 `.env` 要 `docker compose down -v` 重建 volume |
| Flyway 報 `Unsupported Database` | 少了 `flyway-database-oracle` 依賴 |
| `Port 1521 already in use` | 本機已有 Oracle，compose 改成 `"1522:1521"` 並同步改 `DB_URL` |
| Flyway checksum mismatch | 改了已套用的遷移檔；開發階段 `docker compose down -v` 重來，上線後只能新增新版本 |
| `Schema-validation: wrong column type ... number ... expecting number(19,0)` | Oracle + Hibernate 已知地雷。若出現，把 V1 的 `id`、`*_id`、`version` 的 `NUMBER` 改成 `NUMBER(19)` 並重建（尚未上線時） |
| `Schema-validation ... [txn_date] ... found [date (Types#TIMESTAMP)]` | Oracle `DATE` 被 JDBC 回報成時間戳型別；Entity 欄位加 `columnDefinition = "DATE"` |
| `ORA-02291 parent key not found` | 使用的 userId 在 `users` 表不存在 |
| `ORA-00001 ... UK_TXN_IMPORT violated` | V2 遷移沒套用，檢查 `flyway_schema_history` |
| `non-static method ... cannot be referenced from a static context` | 用類別名稱呼叫了實例方法：`CategoryService.create(...)` 應為注入物件 `categoryService.create(...)` |
| `cannot find symbol: class XxxRequest`（測試檔） | 測試與 DTO 不同套件，缺少 import |
| `Unable to convert claim 'iss' ... to URL` | `JwtConfig.ISSUER` 不是網址格式 |
| 測試報 `Could not find a valid Docker environment` | Docker Desktop 沒開 |
| 每個 API 都 401 | 沒帶 `Authorization: Bearer <token>`，或 token 過期（30 分鐘）、簽章不符、`iss` 不對 |
| 註冊送壞掉的 JSON 得到 401 而不是 400 | `/error` 沒加進 `permitAll` |
| 啟動失敗 `app.jwt.secret must be at least 32 bytes` | `JWT_SECRET` 太短，或 yml 縮排錯誤沒讀到 |
| Swagger 出現多餘的 `userId` 參數 | 在 Controller 參數上直接加 `@Parameter(hidden = true)` |
| `Encoded password does not look like BCrypt` 警告 | 用舊測試使用者（密碼 `placeholder`）登入，預期行為 |

## 附錄 B：Windows(cmd) 使用 curl 的注意事項

cmd 不是 bash，Linux/macOS 的範例不能直接貼：
- 行尾的 `\` 不能用，指令要寫成**同一行**
- 不支援單引號，外層用雙引號，JSON 內的雙引號要寫成 `\"`
- 網址含 `&` 時要用雙引號包起來
- 命令列直接打中文可能因編碼(cp950)變亂碼：把 JSON 存成 **UTF-8** 檔案，用 `-d @檔名.json` 並加上 `-H "Content-Type: application/json; charset=utf-8"`
- 最省事的做法：直接用 Swagger UI

```
curl -X POST localhost:8080/api/v1/auth/login -H "Content-Type: application/json" -d "{\"email\":\"me@example.com\",\"password\":\"password123\"}"
curl -H "Authorization: Bearer <token>" localhost:8080/api/v1/accounts
```

## 附錄 C：驗收清單

**Day 1–2**
- [ ] `docker compose up -d` 後資料庫 healthy
- [ ] `/api/v1/ping` 回傳資料庫時間、`/actuator/health` 為 `UP`
- [ ] `flyway_schema_history` 有 V1、V2 紀錄

**Day 3**
- [ ] 帳戶 CRUD 五個端點可用；驗證失敗回 400，找不到回 404（RFC 9457 格式）
- [ ] 用別的使用者讀不到別人的帳戶；更新後 `version` 遞增

**Day 4**
- [ ] 收入/支出/轉帳可建立，轉帳產生兩列且 `transfer_group_id` 相同
- [ ] 餘額正確、分頁與篩選正常且新到舊排序；刪除轉帳兩列一起消失
- [ ] 轉到別人的帳戶回 404，同帳戶互轉回 422
- [ ] 刪除已被交易使用的分類回 409
- [ ] 整合測試全部通過

**Day 5**
- [ ] 重複 email（含大小寫差異）回 409，密碼少於 8 字元回 400
- [ ] `password_hash` 是 BCrypt 格式
- [ ] 登入失敗（錯密碼、不存在帳號）回同樣的 401
- [ ] 不帶 token 回 401，帶 token 成功；別人的 token 讀不到我的資料
- [ ] 所有 Controller 不再使用 `X-User-Id`
- [ ] 全部測試通過

## 附錄 D：面試題總表

**資料庫與 JPA**
1. Oracle 的複合唯一約束遇到 NULL 時，行為跟 PostgreSQL 有什麼不同？怎麼解決？
2. 為什麼金額用 `NUMBER(19,2)` / `BigDecimal` 而不是 `double`？
3. 為什麼餘額用「加總」而不是存成欄位？各有什麼優缺點？
4. Oracle 為什麼要手動替外鍵建索引？複合索引的欄位順序為什麼重要？
5. `update` 方法沒呼叫 `save()`，為什麼資料還是更新了？（Dirty Checking）
6. 兩個請求同時更新同一個帳戶會發生什麼事？（樂觀鎖 `@Version`）
7. Entity 與 DTO 為什麼要分開？

**Spring 與交易**
8. `@Transactional` 加在 private 方法或同類別內部呼叫會怎樣？（AOP 代理）
9. `@Transactional` 預設遇到哪些例外會 rollback？checked exception 呢？
10. 轉帳為什麼要拆成兩列？刪除時為什麼要一起刪？
11. 為什麼建構子注入優於欄位注入？
12. 請描述一個請求從進入伺服器到回應的完整過程。

**API 設計與安全**
13. 為什麼查詢要用 `findByIdAndUserId`？什麼是 IDOR？為什麼找不到回 404 而不是 403？
14. 400、404、409、422 各代表什麼？
15. 密碼為什麼要用 BCrypt 而不是 SHA-256？加鹽解決了什麼問題？
16. JWT 的 payload 加密了嗎？可以放使用者手機號碼嗎？
17. JWT 簽出去後，帳號被盜想立刻讓 token 失效怎麼辦？有哪些做法與取捨？
18. 401 和 403 的差別？
19. 為什麼登入失敗的訊息不能區分「帳號不存在」和「密碼錯誤」？為什麼要做假的密碼比對？
20. 為什麼 CSRF 可以關閉？什麼情況下要重新開啟？

**測試**
21. 單元測試和整合測試各自抓得到什麼問題？為什麼整合測試要用 Testcontainers？
22. 為什麼整合測試不用 `@Transactional` 包住？

## 附錄 E：待完成項目與建議順序

| 優先 | 內容 | 理由 |
|---|---|---|
| **必做** | 預算與月報表（分類支出統計、預算 vs 實際） | 專案的「財務分析」賣點，也是 SQL 功力最能發揮的地方 |
| **必做** | Dockerfile、GitHub Actions CI、README、架構圖 | 沒有這些面試官不會點進去看，投資報酬率最高 |
| 選做 | 定期交易（排程 `@Scheduled`） | 展示背景任務，但不是核心 |
| 選做 | CSV 匯入 | 展示冪等性（`import_hash`）與檔案處理 |
| Roadmap | 花費分析與異常偵測、LLM 月度摘要、儲蓄目標、退休試算、投資組合追蹤 | 只寫在 README，投資與選股建議保持「資料分析與參考資訊」定位並加上免責聲明 |
| 進階 | Refresh token、`LOWER(email)` 函數索引、keyset 分頁、自訂 401/403 的 ProblemDetail 回應 | 有餘力再做 |

**README 建議包含**：專案簡介、技術選型、架構圖（可直接用本手冊的 Mermaid ER 圖）、如何啟動（`docker compose up -d` + `./mvnw spring-boot:run`）、環境變數（`JWT_SECRET` 等）、Swagger 使用步驟（Authorize）、設計決策（為什麼餘額用加總、為什麼轉帳拆兩列、Oracle NULL 唯一約束的處理）、Roadmap。

**每天都要有 commit，訊息寫清楚**：面試官會看 commit 歷史，這比最終程式碼更能反映你的工作習慣。
