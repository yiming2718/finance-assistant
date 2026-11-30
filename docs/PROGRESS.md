# 專案進度與規劃

> 整理日期：2026-11-27
> 對照文件：[HANDBOOK.md](HANDBOOK.md)（專案手冊，Day 1 ~ Day 5）
> 盤點方式：比對手冊與 repo 的程式碼、git 歷史，並確認可以編譯（`./mvnw compile`）。**測試還沒在本次盤點中執行。**

---

## 1. 總結

**Day 1–4 已全部完成並 commit；目前在 Day 5，S1、S2 已完成，S3、S4 還沒做。**

| Day | 主題 | 狀態 | Commit |
|---|---|---|---|
| Day 1 | ER 圖與資料表設計 | ✅ 完成 | `0147895`（11/16） |
| Day 2 | 專案骨架、Docker Compose、`/ping` | ✅ 完成 | `0147895`（11/16） |
| Day 3 | 帳戶 CRUD、統一例外處理、單元測試 | ✅ 完成 | `053967a`（11/19） |
| Day 4 | 分類、交易、轉帳、Testcontainers、V2 修正 | ✅ 完成 | `053967a`（11/19） |
| Day 5 | 註冊、登入與 JWT | 🟡 進行中（S1、S2 完成；S3、S4 未做） | `ec9e7c4`（11/23）＋ 未提交的檔案 |

> 附錄 E 的「每天都要有 commit」：Day 1–2、Day 3–4 各自合併成一個 commit。往後建議每完成一個 S 或每一天就 commit 一次。

---

## 2. Day 5 細項（手冊 5.2 ~ 5.5）

| 步驟 | 內容 | 狀態 | 說明 |
|---|---|---|---|
| **S1** 5.2 | `JwtProperties` / `JwtConfig` / `JwtService` / `TokenResponse` / `JwtServiceTest` | ✅ 已 commit | 內容與手冊一致 |
| **S2** 5.3 | `User` / `UserRepository` / auth DTO / `AuthService` / `AuthController` / `SecurityConfig` / `ConflictException` / `AuthenticationFailedException` / `GlobalExceptionHandler` 新增 409、401 | ✅ 已寫好，**未 commit** | `/me` 照手冊提示先註解掉 |
| **S3** 5.4 | `CurrentUserId`、三個 Controller 改用 `@CurrentUserId`、打開 `/me`、`OpenApiConfig` | ⬜ 未做 | 見第 3 節 |
| **S4** 5.5 | `AuthServiceIntegrationTest` | ⬜ 未做 | |

### ⚠️ 目前狀態的風險：S2 做完、S3 還沒做

`SecurityConfig` 已經要求所有業務 API 都要帶 token，但 `AccountController`、`CategoryController`、`TransactionController` 共 16 處仍從 `X-User-Id` 標頭取得使用者。
也就是說，任何持有合法 token 的人，只要改 `X-User-Id` 就能讀寫別人的資料（IDOR，手冊附錄 D 第 13 題）。

**建議：S3 做完再 commit**，不要讓 main 上出現「需要登入，但身分可以偽造」的版本。

---

## 3. 剩下的 Day 5 工作（照手冊）

1. **S3（5.4）**
   - 新增 `security/CurrentUserId.java`
   - 三個 Controller：`@RequestHeader(USER_HEADER) Long userId` 改成 `@CurrentUserId Long userId`，刪除 `USER_HEADER` 常數，加上 import
   - `AuthController`：取消 `CurrentUserId` import 與 `/me` 的註解
   - 新增 `security/OpenApiConfig.java`
   - 照 5.4 的端對端驗證 1–6 步，在 Swagger 中走一遍（第 6 步就是驗證越權問題已經修好）
   - 舊的測試資料（密碼 `placeholder`）無法登入，必要時執行 `docker compose down -v` 重置
2. **S4（5.5）**：新增 `auth/AuthServiceIntegrationTest.java`
3. `./mvnw test` 全部通過後 commit，例如：`feat(auth): register, login and JWT-based current user`

---

## 4. 驗收清單現況（手冊附錄 C）

✅ 表示從程式碼與測試看起來已經滿足；🔲 表示需要啟動 App 或跑測試才能確認；⬜ 表示還沒做。

**Day 1–2**
- 🔲 `docker compose up -d` 後資料庫狀態為 healthy
- 🔲 `/api/v1/ping` 回傳資料庫時間、`/actuator/health` 為 `UP`
- 🔲 `flyway_schema_history` 有 V1、V2 的紀錄（兩個遷移檔都在）

**Day 3**
- ✅ 帳戶 CRUD 五個端點；驗證失敗回 400、找不到回 404（ProblemDetail）
- ✅ 讀不到別人的帳戶（`findByIdAndUserId`，`AccountServiceTest` 有測）；`Account` 有 `@Version`、樂觀鎖衝突回 409

**Day 4**
- ✅ 收入／支出／轉帳；轉帳產生兩列且 `transfer_group_id` 相同（有整合測試）
- ✅ 餘額、分頁、新到舊排序；刪除轉帳時兩列一起刪（有整合測試）
- ✅ 轉到別人的帳戶回 404（有整合測試）；同帳戶互轉回 422（`BusinessRuleException`）
- ✅ 刪除已被交易使用的分類回 409（有整合測試）
- 🔲 整合測試全部通過（需要開著 Docker Desktop 執行 `./mvnw test`）

**Day 5**
- ✅ 重複 email（含大小寫差異）回 409、密碼少於 8 字元回 400（程式碼已具備，S4 的測試會覆蓋）
- ✅ `password_hash` 使用 BCrypt
- ✅ 登入失敗（錯密碼、不存在的帳號）回同樣的 401
- 🔲 不帶 token 回 401、帶 token 成功
- ⬜ 別人的 token 讀不到我的資料 ← **要等 S3 完成**
- ⬜ 所有 Controller 不再使用 `X-User-Id` ← **S3**
- ⬜ 全部測試通過 ← **S4 完成後執行**

---

## 5. 與手冊「0.3 最終專案結構」的差異

| 項目 | 狀態 |
|---|---|
| `security/CurrentUserId`、`security/OpenApiConfig` | ⬜ 缺（S3） |
| `test/auth/AuthServiceIntegrationTest` | ⬜ 缺（S4） |
| `README.md` | ⬜ 缺（Day 5 之後必做） |
| `docker-compose.yml`、`application.yml` | 實際檔名是 `.yaml`，Spring Boot 與 Docker Compose 都能讀，功能相同。要和手冊一致可以改名，不改也沒關係 |
| `test/FinanceAssistantApplicationTests.java` | 手冊沒列，但 repo 有（Initializr 預設的 `contextLoads`），可以保留 |
| 其他 package 與檔案 | ✅ 與手冊一致 |

---

## 6. Day 5 之後的規劃（依手冊附錄 E）

已經過 11 天（11/16 → 11/27），以一個月計算，剩下約 19 天（到 12/16 左右）。

| 建議日期 | 項目 | 優先 | 完成標準 |
|---|---|---|---|
| 11/27–11/28 | **Day 5 收尾**：S3、S4 | 必做 | 附錄 C 的 Day 5 全部勾選、commit |
| 11/29–12/01 | **預算**：Budget Entity／CRUD（`budgets` 表已在 V1 建好） | 必做 | 同一個月同一分類重複設定回 409；讀不到別人的預算 |
| 12/02–12/04 | **月報表**：分類支出統計、預算 vs 實際（用原生 SQL：GROUP BY／LEFT JOIN budgets） | 必做 | 整合測試驗證金額；展示「JPA + 原生 SQL」 |
| 12/05 | **Dockerfile**（多階段建置），docker-compose 加入 app 服務 | 必做 | `docker compose up` 可以同時啟動資料庫與 API |
| 12/06 | **GitHub Actions CI**：JDK 21 + `./mvnw verify`（GitHub runner 有 Docker，Testcontainers 可以直接跑） | 必做 | README 放上 CI badge |
| 12/07–12/08 | **README + 架構圖**（內容依附錄 E 建議） | 必做 | 陌生人照著 README 能在 5 分鐘內跑起來 |
| 12/09–12/11 | 選做：**CSV 匯入**（`import_hash` + V2 部分唯一索引已預留） | 選做 | 同一個檔案重複上傳不會重複入帳 |
| 12/12–12/13 | 選做：**定期交易**（`recurring_rules` 已建表，`@Scheduled`） | 選做 | 同一天重跑不會重複產生交易 |
| 12/14–12/16 | 緩衝：附錄 D 面試題演練、整理 commit 歷史；有餘力再做「進階」項目 | — | 能對著程式碼回答附錄 D 的 22 題 |

**Roadmap（只寫在 README，不實作）**：花費分析與異常偵測、LLM 月度摘要、儲蓄目標、退休試算、投資組合追蹤。投資相關功能維持「資料分析與參考資訊」的定位，並加上免責聲明。

**進階（有餘力再做）**：Refresh token、`LOWER(email)` 函數索引、keyset 分頁、自訂 401/403 的 ProblemDetail 回應。

---

## 7. README 可以強調的亮點

- 依功能分包（package by feature）
- Oracle 部分唯一索引處理 NULL（V2），以及複合索引、外鍵索引、CHECK 約束的設計——資料庫背景轉職的最大賣點
- Flyway 管理 schema，Hibernate 用 `ddl-auto: validate` 只做驗證
- 餘額用加總計算、轉帳拆成兩列（手冊 1.2 的設計決策）
- 登入防帳號列舉與計時攻擊（統一錯誤訊息 + `dummyHash`）
- RFC 9457 ProblemDetail 統一錯誤格式
- Testcontainers 對真實 Oracle 跑整合測試
