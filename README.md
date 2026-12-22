# 出逃计划 — 旅游助手

（仓库名：`Travel-Assistant-Agent`）

面向多人出行的旅行协作规划项目。把方案、每日安排、交通、住宿和费用集中管理，支持成员共同编辑行程、比较候选景点、检查预算与时间冲突。

项目基于 **Java 21、Spring Boot 和 Maven**，提供浏览器联调页面、REST API 和控制台客户端。基础行程管理与本地景点检索无需外部密钥，高德查询与 DeepSeek 文字建议可按需启用。

## 核心功能与当前边界

| 能力 | 当前实现 |
| --- | --- |
| 账号与登录 | 注册、登录与基于会话的身份认证 |
| 行程管理 | 管理方案、每日安排、交通、住宿和费用五个板块 |
| 规划草案与确认保存 | 填目的地、日期、人数、预算后生成逐日草案；缺项会逐条反问，并检查日期与预算；用户点「确认保存」才写进行程，重启后可读回 |
| 成员协作 | 邀请成员、按板块授权、评论、候选投票截止时间及历史内容恢复 |
| 候选与投票 | 汇总候选方案或景点，通过投票辅助共同决策 |
| 预算与时间检查 | 汇总费用、按币种分摊并给出线下结算建议，检查重复地点、安排密度、已填交通衔接与有证据的开放时段 |
| 全国景点检索 | 查询本地景点知识库；当前 15,177 条记录，按省分片维护。北京、上海、深圳为当前重点核验城市 |
| 导出与归档 | 导出文本行程，归档及恢复行程 |
| 对话式入口 | 工作台规划视图 `/planner.html#plan` 一句话说需求，由模型解析意图与槽位（目的地、天数、人数、预算、日期、偏好），日期与数值边界由 Java 校验；缺项改为点选补问，闲聊、找吃的、问天气分流到各自链路 |
| Agent 运行时 | `AgentProvider` 契约 + 注册表 + L1 编排层；票务、天气、灵感、美食按子 Agent 提供能力，主 Agent 汇总全量供料后整理草案再投票；缺密钥、超时或报错按 `DEGRADED` 如实降级，不编造结果 |
| 美食推荐 | 内置美食 Provider，经高德与百度双源取餐饮 POI；距离统一在 GCJ-02 下按直线距离计算；外部事实一律标注未核验，评分与人均未知时写未知 |
| 购票辅助 | 北京三景点深度规则建议、行程检查与用户自报购票登记；其他景点保留官方入口查询 |

Agent 由模型看着工具清单自己决定查什么，工具执行仍在 Java 侧。可用工具 9 个：地名核实、景点检索、天气、餐饮、行程草案、购票建议、灵感候选、路线规划（两点间步行 / 驾车 / 公交）、三评委投票。**规划草案到确认保存的闭环已实现**：填需求 → 生成带景点 ID、来源与未知项的逐日草案 → 缺项补问 → 日期与预算检查 → 用户确认保存 → 重启后读回。生成草案和生成确认载荷都不会自动写库，只有用户点「确认保存」才落到正式行程。未配置模型时仍返回检索候选与规则结论，只是没有文字建议。


### 三种状态不要混为一谈

| 状态 | 判断依据 |
| --- | --- |
| 已实现 | 代码中存在对应入口与实现，能编译运行，本文件描述的能力即以此为准 |
| 已测试 | 仓库内已有对应测试类并通过 `mvn verify` 与 `tools/acceptance.py`；**未执行的测试不算通过** |
| 后续计划 | 只在 `docs/` 设计与版本规划里出现，代码中还没有落地 |

测试结果只适用于执行时的代码和环境。提交前可按[开发检查](#开发检查)复跑测试。默认回归使用隔离的 JSON 数据目录，真实 MySQL 回归需要单独配置测试库。正式验收范围见[需求文档](docs/需求文档.md)与 [验收记录](reports/current/)。

## Web 页面开发

网页项目位于 `travel-web/`，主要目录如下。

- `src/main.js`、`src/App.vue` 负责应用启动。
- `src/views/` 存放页面，`src/components/` 和 `src/features/` 存放共享及业务组件。
- `src/router/` 管理页面路由，保留现有 HTML 地址。
- `src/stores/` 管理工作台共享状态。
- `src/assets/` 存放参与构建的样式，`public/` 存放直接提供访问的静态资源。
- `src/services/` 封装 HTTP 请求，`src/composables/` 存放可复用逻辑。
- 根目录仅保留 `index.html`。Vue Router 管理页面导航，服务端将已知页面路由转发到该入口。
- 页面样式按路由加载。旧的 `.html` 页面地址会跳转到对应路由。

- `pages/` 保存各页面入口，`features/planner/` 保存规划视图组件和工作台逻辑。
- `styles/` 保存页面与功能样式，`services/` 保存公共 HTTP 请求逻辑。
- `entries/` 负责启动页面，`features/console/` 保存接口测试台组件与请求逻辑，`composables/` 保存共享交互逻辑。

原七个页面保留 URL，另提供免登录的 `/demo.html` 本地演示。页面交互由 Vue 组件和响应式状态管理，地图 SDK、语音识别及下载通过浏览器接口接入。

服务端 Maven 构建需要 Node.js 24 和 npm。构建会按锁文件将依赖安装到用户缓存目录，生成的网页放在服务端 `target/generated-web/` 并打入 JAR。Windows 本地启动脚本默认优先读取 `travel-server/target/generated-web/static/`，缺失的资源从 JAR 加载。只修改 Vue 时，在项目根目录运行 `node travel-web/build.mjs` 后刷新 [8080 首页](http://localhost:8080/) 即可验收。修改后端或发布独立 JAR 时，仍需重新打包并重启。

前端开发时，先启动后端，再进入 `travel-web` 执行 `npm run dev`，打开终端显示的地址。开发服务默认将 `/api` 代理到 `http://127.0.0.1:8080`。后端使用其他地址时，可通过环境变量 `TRAVEL_WEB_API_URL` 指定。生产构建使用 `npm run build`，构建后可用 `npm run preview` 预览。

## 快速开始

### 1. 准备环境

- JDK 21。
- Maven 3.9，作为建议使用的构建版本。**若 `mvn` 不在 PATH**，不必改系统环境变量：
  - 门禁脚本支持 `MVN=/path/to/mvn bash tools/gate.sh`，或设置 `MAVEN_HOME` 后直接 `bash tools/gate.sh`（脚本会自动探测 `$MAVEN_HOME/bin/mvn`）；
  - 直接执行 `mvn` 命令时，先确保 `<maven>/bin` 在当前 shell 的 PATH 中。
- Python 3.10+：用于知识库维护和真实服务回归，基础服务启动无需 Python。
- Windows 命令使用 PowerShell 7（`pwsh`）。以下命令均在项目根目录执行。

### 2. 构建并启动服务端

在项目根目录执行 `mvn clean verify`，生成服务端和客户端 JAR。Windows 下重新构建前，请先停止正在运行的项目 JAR，避免文件被占用。

**快速体验（无需 MySQL）**

在 PowerShell 7 中运行以下命令。本次启动使用 JSON 保存业务数据，退出后文件仍保留在 `data/`。切换回 MySQL 时不会自动导入这些记录。

```powershell
java -jar travel-server/target/travel-server-0.1.0-SNAPSHOT.jar --travel.persistence=json
```

打开 [首页](http://localhost:8080/)，点击右上角的 [登录](http://localhost:8080/login)，登录后进入行程工作台。可访问 [健康检查](http://localhost:8080/api/health) 确认服务是否就绪。使用其他端口时，请同步修改链接中的 `8080`。

**日常使用（默认 MySQL）**

先按下方 [MySQL 配置与升级](#mysql-配置与升级)准备数据库。首次配置时，将根目录的 `.env.example` 复制为 `.env`，已有配置请直接编辑，避免覆盖。填写数据库连接信息。使用自然语言模型对话时再填写 `DEEPSEEK_API_KEY`，地图密钥按需配置。

Windows 用户可双击 `tools\run-server.bat` 启动网页服务，或双击根目录的 `run-client.bat` 同时使用本地服务和控制台。启动脚本会读取 `.env`，并将 `AMAP_API_KEY` 映射到 `AMAP_KEY`。修改配置后需要重启服务。指定网页服务端口可运行 `.\tools\run-server.bat 18080`。

网页入口包括行程工作台 `planner.html`、接口测试台 `api-console.html`、窄屏页面 `mobile.html`、个人中心 `settings.html`、美食推荐 `food.html` 和管理后台 `/admin`（需要 `X-Admin-Token`）。

**Bash 环境启动**：Git Bash / Linux / macOS 下用 `bash tools/run-server.sh [端口]`，同样读取 `.env`、把 `AMAP_API_KEY` 映射为 `AMAP_KEY`、只回显各密钥有无；JAR 不存在时会提示先构建。

不想用脚本时，也可以在 IDE 的运行配置里一次性填好环境变量（`AMAP_KEY`、`BAIDU_AK`、`DEEPSEEK_API_KEY`），之后直接点运行按钮，效果相同。

> 这些只是**本地开发**的启动方式。部署给最终用户时，密钥配置在服务端进程的环境变量里，用户只需用浏览器访问，无需安装任何东西，也接触不到密钥。生产部署的硬化清单（单实例定位、HTTPS 反代、优雅停机、健康监控、日志、备份恢复、容器化、上线前安全清单）见 [部署说明](docs/部署说明.md)。

### MySQL 配置与升级

正常运行默认使用 MySQL，覆盖账号、行程、邀请、留言、修改记录、候选、选票和演示订单；全国景点索引、来源证据和购票规则沿用现有文件流程。

#### 新建数据库

1. 准备 MySQL 8.0+。从项目根目录进入 MySQL 客户端，使用具备建库建表权限的账号执行 `SOURCE sql/travel_assistant.sql;`。[初始化脚本](sql/travel_assistant.sql)创建 `travel_assistant` 库、8 张业务表、编号分配表 `travel_id_sequence` 和导入记录表 `travel_import_history`。自定义库名时，请同步修改脚本中的建库语句、`USE` 和 JDBC 地址。
2. 在本地 `.env` 中填写 `SPRING_DATASOURCE_USERNAME` 和 `SPRING_DATASOURCE_PASSWORD`。默认连接本机 `3306/travel_assistant`，其他地址通过 `SPRING_DATASOURCE_URL` 设置。应用账号需要建表、查询和写入权限。不要提交真实凭据。
3. 使用启动脚本运行服务。使用 IDE 或直接执行 `java -jar` 时，请在进程环境中设置同名变量，Spring Boot 不会自动加载 `.env`。数据库连接或建表失败时，服务会停止启动。

#### 升级已有 MySQL 数据库

先停止服务和其他写入方，备份数据库，核对脚本中的 `USE travel_assistant` 是否指向目标库。初始化脚本不会更新已有表结构。

| 现有情况 | 操作 |
| --- | --- |
| 旧表仍使用 `scope_id`、`ref_id`、`actor` 等通用列 | 在 MySQL 客户端执行 [字段迁移脚本](sql/simplify_business_columns.sql) `SOURCE sql/simplify_business_columns.sql;`。DDL 会隐式提交，请先确认备份可用。 |
| 已使用业务列，希望把历史编号统一改为数字 | 可选执行 [编号迁移脚本](sql/migrate_record_ids.sql) `SOURCE sql/migrate_record_ids.sql;`。保留 `travel_id_migration_map` 以便查找新编号，原有链接需更新。 |
| 只需补齐当前表结构的注释 | 使用[注释升级脚本](sql/annotate_existing_tables.sql)。 |

迁移后对照[数据库设计](docs/数据库设计.md)核对字段和关联，再启动服务并检查已有行程、候选和选票。

#### 从 JSON 导入 MySQL

先停旧服务并备份，在**空业务表**上，在 `application.yml` 中设置 `travel.mysql.import-json=true`，确认 `travel.data-directory` 指向旧数据目录后启动。全部导入与完成标记在同一事务提交；失败回滚，非空目标拒绝覆盖。已完成的导入不会在重启后重复执行。完成后将 `travel.mysql.import-json` 改回 `false`。源文件不会被修改或删除。

每个实体单独一行，标识、行程关联和订单归属建立索引，复杂内容保留 JSON，避免本阶段大规模重写领域模型。账号名保持大小写敏感；候选与投票人组合具有唯一约束。批量邀请、候选连带删票等仓库操作使用事务。

当前仍按**单服务实例**部署：业务层版本校验依赖进程内锁，会话与限流也未共享；尚未统一行程更新、修改记录及邀请等跨服务事务。更换数据库不等于完成水平扩容。测试资源中的 `application-default.properties` 仅用于 JSON 回归测试，不会打包进入应用；生产启动不使用该测试配置。启动建表仅用于当前初始结构，未来修改结构应增加显式迁移。

适配器测试使用 H2 的 MySQL 兼容模式；真实 MySQL 测试需另行设置 `MYSQL_TEST_URL`、`MYSQL_TEST_USER`、`MYSQL_TEST_PASSWORD` 指向专用空测试库，再执行 `mvn -pl travel-server -am -Dtest=MysqlPersistenceTest -Dsurefire.failIfNoSpecifiedTests=false test`。未配置时该项跳过，不能视为真实 MySQL 联调已通过。

真实 MySQL 业务回归可使用测试配置档 `mysql-business`：将 `MYSQL_TEST_URL`、`MYSQL_TEST_USER`、`MYSQL_TEST_PASSWORD` 指向独立、可清理的测试库，再运行：

```powershell
mvn -pl travel-server -am -Dspring.profiles.active=mysql-business -Dtest=AccountApiTest,ItineraryCrudTest,ItineraryInvitationTest,CollaborationApiTest,CandidateApiTest,BudgetAnalysisTest,ArchiveExportTest,OptimisticLockConcurrencyTest,MysqlPersistenceTest -Dsurefire.failIfNoSpecifiedTests=false test
```

真实进程回归入口仍为 `python -B tools/acceptance.py`，默认显式使用隔离 JSON；设置 `ACCEPTANCE_PERSISTENCE=mysql` 并提供上述 `MYSQL_TEST_*` 后可测试独立 MySQL 库，覆盖重启持久化和沙箱订单支付、退款、幂等及账号隔离。请使用空测试库，不要指向正式业务库。若构建 JAR 被占用，可通过 `ACCEPTANCE_SERVER_CLASSPATH` 指定已编译类和依赖，启动同样的真实服务进程；默认仍验证 JAR 启动。

远程生产连接应配置 `sslMode=VERIFY_IDENTITY` 及可信证书，参见 [Connector/J 连接安全说明](https://dev.mysql.com/doc/connector-j/en/connector-j-reference-using-ssl.html)。

### 3. 体验一次行程管理

1. 注册账号并登录。
2. **快速上手**：两种入口，任选其一。
   - 工作台规划视图 `planner.html#plan`：一句话说需求（如「下周六带爸妈去武当山玩四天，预算六千」），系统解析意图与槽位，缺项改为点选补问；
   - 接口测试台 `api-console.html`：「规划草案 → 确认保存」卡片，填目的地、出发/返回日期、人数、预算，点「① 生成草案」。缺项会逐条列出补问，日期或预算异常会给出检查提示；确认无误后填标题、点「② 确认保存为行程」，系统才会真正写库。
3. 也可以直接创建行程，手动填写方案与出行信息。
4. 编辑每日安排、交通、住宿和费用；多人协作时可邀请成员并分配板块权限。
5. 查看预算分析和行程检查提示，调整安排。
6. 导出文本行程；需要收起的行程可归档，之后可恢复。

浏览器页面用于开发联调。完整接口及请求示例见 [REST 接口文档](docs/服务端REST接口文档.md)。

### 4. 使用控制台客户端（可选）

Windows 下双击根目录的 `run-client.bat` 进入交互模式。脚本优先复用健康的本地服务，找不到服务时会尝试启动后台服务。端口依次取 `TRAVEL_CLI_PORT`、`SERVER_PORT`、`8080`。若端口被其他程序占用，请更换端口。

已有服务运行时，也可以在另一个终端直接连接：

```powershell
java -jar travel-client/target/travel-client-0.1.0-SNAPSHOT.jar http://localhost:8080
```

有真实终端且不传子命令时进入 JLine 交互命令台；无交互终端时执行服务连通性检查。CLI 能力、沙箱购票演示、自驾与停车用法见[CLI 使用文档](docs/CLI使用文档.md)。也可以直接查询景点：

```powershell
.\run-client.bat attractions 杭州
```

## 可选配置

环境变量在启动服务端前设置，修改后需重启服务。

| 环境变量 | 默认值 | 用途 |
| --- | --- | --- |
| `TRAVEL_PERSISTENCE` | `mysql` | 业务存储模式，可设为 `json` 进行本地体验 |
| `TRAVEL_CLI_PORT` | 跟随 `SERVER_PORT` | Windows 本地客户端启动器使用的端口 |
| `SERVER_PORT` | `8080` | 服务端口；修改后需同步调整页面地址和客户端服务地址 |
| `SPRING_DATASOURCE_URL` | 本机 `3306/travel_assistant` | 默认 MySQL 业务库 JDBC 地址 |
| `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD` | 空 | 默认 MySQL 模式必填，通过环境注入 |
| `TRAVEL_DATA_DIR` | `./data` | 知识库与配置目录；JSON 模式含业务数据，相对路径以启动目录为准 |
| `ATTRACTION_KB_PATH` | 数据目录下的 `attractions_index.json` | 只读景点运行索引路径 |
| `TICKET_RULE_FILE` | 数据目录下的 `ticket_rules.json` | 三景点规则与字段级来源，人工核验快照 |
| `TICKET_CHANNEL_FILE` | 数据目录下的 `ticket_channels.json` | 人工维护的官方购票入口文件路径 |
| `AMAP_KEY` | 空 | 高德 Web 服务密钥，也接受 `AMAP_API_KEY`。工作台通过登录后可用的 `/api/map/base` 获取高德静态底图，拖动和缩放停止后刷新。需开通静态地图权限，地点、天气和路线查询也使用此密钥。 |
| `AMAP_TIMEOUT_MS` | `4000` | 高德查询超时（毫秒） |
| `BAIDU_AK` | 空 | **百度地图开放平台**的 AK，第二数据源（餐饮 POI）；缺失时该链路降级，不编造结果。同样属于地图数据接口 |
| `BAIDU_TIMEOUT_MS` | `4000` | 百度查询超时（毫秒）。`BAIDU_SK` 只供 Python 侧 SN 签名用，Java 服务不读取 |
| `DEEPSEEK_API_KEY` | 空 | 模型密钥，启用文字建议。三个密钥里只有这一个产生 token 计费 |
| `DEEPSEEK_BASE_URL` | `https://api.deepseek.com` | 模型服务地址。用硅基流动时填 `https://api.siliconflow.cn/v1` |
| `DEEPSEEK_MODEL` | `deepseek-chat` | 模型名称。硅基流动的模型名带厂商前缀，如 `deepseek-ai/DeepSeek-V3.2` |
| `DEEPSEEK_TIMEOUT_MS` | `60000` | 模型调用超时（毫秒）。低于 45 秒会与对话 Agent 的总预算冲突 |
| `TRAVEL_AGENT_PROVIDERS_ENABLED` | `true` | 是否读取 `数据目录/agent_providers.json` 的外部 Agent Provider 配置；`false` 时只用内置 Provider |
| `SESSION_COOKIE_SECURE` | `false` | 会话 Cookie 是否只允许 HTTPS 传输；**对外部署时设为 `true`** |

三个密钥分属两类服务，别混：`AMAP_KEY` 与 `BAIDU_AK` 是**地图数据 API**，返回 POI、天气、路线这类结构化数据，按调用次数计配额；`DEEPSEEK_API_KEY` 是**大模型 API**，返回生成的文本，按 token 计费。高德和百度各自也有自己的大模型平台（如百度的千帆），那是另一个开放平台、另一套密钥，本项目没有使用。

运行时的模型用量可在 `GET /api/agent/status` 的 `usage` 字段查看：本进程的调用次数、输入输出 token 与最近一次是谁调的。**只有用量没有余量**——硅基流动的余额接口 `/v1/user/info` 已下线（返回 410），程序侧查不到账户余额，只能到控制台看。

PowerShell 7 示例：按需替换占位值，仅设置在当前终端会话中。

```powershell
$env:AMAP_KEY = '替换为你的高德 Web 服务密钥'
$env:DEEPSEEK_API_KEY = '替换为你的 DeepSeek API 密钥'
java -jar travel-server/target/travel-server-0.1.0-SNAPSHOT.jar
```

未配置高德时，地点、天气和路线查询不可用，规划结果会提示缺少实时天气。未配置模型或模型调用失败时，规划服务仍可返回检索候选及提示，不生成模型文字建议。本地行程、预算、协作和景点检索可独立使用。

自定义数据目录时，如需继续使用仓库中的景点索引和购票入口，应通过 `ATTRACTION_KB_PATH`、`TICKET_CHANNEL_FILE` 分别指定对应文件；深度购票助手还需通过 `TICKET_RULE_FILE` 指定规则文件。真实密钥、账号、会话与用户行程不得写入提交或交付材料。

## 开发与数据维护

### 开发检查

在项目根目录依次执行：

```powershell
python -B tools/kb_shards.py --check
python -B tools/build_attraction_index.py --check
python -B tools/agent/check_provider_contract.py --self-test
python -B tools/agent/check_provider_contract.py
python -B tools/agent/food_provider_server.py --self-test
python -B tools/agent/plan_vote.py
python -B tools/kb_quality_gate.py
$env:PYTHONPATH = "tools" + [IO.Path]::PathSeparator + $env:PYTHONPATH
python -B -m unittest kb.test_coordinates -v
mvn clean verify
python -B tools/acceptance.py
```

以上与 `tools/gate.sh` 对齐：检查分片和索引一致性、Provider 契约及自测、投票规则、知识库治理和坐标转换，再执行 Maven 测试与覆盖率检查、真实 HTTP 业务及进程重启恢复回归。最后一步依赖前一步生成的服务端 JAR。

治理审计要求存量欠账在 `tools/kb_quality_waivers.json` 逐项登记理由与证据；未登记的新失败、欠账恶化或豁免过期都会让门禁失败。**推荐直接用 `bash tools/gate.sh` 一次跑完上述全部检查**，脚本会自动探测 `MVN` 或 `MAVEN_HOME`。

回归脚本自动启动隔离服务，使用仓库外临时数据目录和随机端口，不调用外部 API，不修改现有业务数据。具备 Bash 环境时，可用 `bash tools/gate.sh` 执行同一流程。自动化检查通过后，仍需按需求完成团队正式验收。

### 知识库维护

知识库保留全国景点检索范围，当前 **15,177 条**记录、按省分成 30 个分片；北京、上海、深圳为当前重点核验城市。字段有值不等于已核验，历史快照不代表实时信息；未知票价不能视为免费，未知开放时间不能视为全天开放。

`data/china_attractions.json` 是 14.0 MiB 的单行产物，不直接编辑。编辑源按省切成 30 个小文件，放在 `data/attractions/`，每个文件一条记录一行，最大 1,120 KiB。改广东某景点的票价，只需打开 `广东省.json` 改那一行，再一键同步：

```powershell
python -B tools/kb_shards.py --check   # 确认分片与当前主库一致
python -B tools/kb_shards.py --sync    # 分片 -> 主库 -> 运行索引
```

`--sync` 按需写回主库，再按需重建 `data/attractions_index.json`。索引带构建时间戳，内容一致时跳过重建，避免无意义的字节变化。`--check` 要求分片合成结果与主库逐字节一致：改了分片没同步、绕过分片直接改主库、分片缺失或位置漂移，门禁都会失败。

主库记录原本不按省聚簇，分片里的 `positions` 保存每条记录在原数组中的下标，合成时按下标归位。`manifest.json` 登记顶层字段、城市简介和分片清单；增减分片要同步改清单，或运行 `--split` 从主库重建。旧治理脚本若直接改了主库，同样用 `--split` 反向对齐。需要按字段浏览全库时，可临时运行 `tools/kb_modules.py --split` 生成本地视图，该目录不入库、用完可删。

字段级来源、核验日期与必要证据集中维护。候选扫描和预览默认写入系统临时目录 `travel-assistant-kb-work/`，审查采用后才纳入 `reports/evidence/`；历史治理记录不作为当前核验结论。当前范围及核验情况见 [知识库范围与完整度清单](reports/current/知识库范围与最全景点清单.md)。

## 攻略草案与费用

规划接口、聊天正文和 CLI 卡片共享 `guide` 结构：按实际坐标分组，展示假设时间轴、三餐附近候选、酒店往返/景点间路线、休息、备选及未覆盖日期。开放时间只作可解析范围的检查，复杂季节时段和预约仍需确认。未知报价不计零，账本区分参考和用户确认的全团费用，支持按费用键修改后重算。老幼票价、铁路余票、共享车辆库存和商家营业状态仍不能作为已核验事实。使用入口与具体字段见 [CLI 使用文档](docs/CLI使用文档.md)和[接口文档](docs/服务端REST接口文档.md)。

## 项目结构

| 路径 | 用途 |
| --- | --- |
| `travel-server/` | Spring Boot 后端、REST API 与浏览器联调页面 |
| `travel-client/` | 控制台客户端 |
| `travel-mobile/` | Flutter 移动客户端；运行、接口和验证边界见其 [README](travel-mobile/README.md) |
| `data/` | 全国源库产物、`attractions/` 按省分片编辑源、运行索引与购票配置；业务运行数据由各 `Store` 按需创建，不提交 |
| `tools/` | 构建检查、数据维护与回归入口 |
| `reports/` | `current/` 为当前核验清单，`evidence/` 为来源证据，`archive/` 为历史治理记录 |
| `docs/` | 需求、架构、接口、能力规划与开发日志 |

## 文档导航

- 需求与验收：[需求文档](docs/需求文档.md)、[基础业务闭环逐环节验收](reports/current/基础业务闭环-逐环节验收-2026-11-08.md)、[测试闭环逐项验收](reports/current/测试闭环-逐项验收-2026-11-08.md)。
- 架构与实现：[架构设计](docs/架构设计.md)、[业务功能技术实现方案](docs/业务功能技术实现方案.md)、[框架升级迁移计划](docs/框架升级迁移计划.md)（Spring Boot 3.5 已 EOL，止血到 3.5.16，4.x 大迁移暂存待裁定）。
- 接口与配置：[服务端 REST 接口文档](docs/服务端REST接口文档.md)、[部署说明](docs/部署说明.md)。
- 能力与规划：[各版本功能模块](docs/旅行助手-各版本功能模块.md)、[多 Agent 与票务能力方案](docs/多Agent与票务能力方案.md)；规划内容以代码实现和验收结果为准。
- Agent 设计与实现：[接入规范](docs/Agent接入规范.md)（已落地为 `AgentProvider` 契约）、[运行时架构](docs/Agent运行时架构设计.md)（L1 编排与投票已实现）、[美食 Agent](docs/美食Agent架构设计.md)（已实现，外部 POI 来源待核验）、[多 Agent 方案投票编排设计](docs/多Agent方案投票编排设计.md)。
- 知识库与证据：[知识库架构与周更工作流](docs/知识库架构与周更工作流.md)、[当前范围与完整度清单](reports/current/知识库范围与最全景点清单.md)、[来源证据](reports/evidence/)。
- 项目协作：[开发日志](docs/开发日志/)、[协作规则](AGENTS.md)。

## 许可证

本项目采用 [MIT License](LICENSE)。
