# 出逃计划 · 旅游助手

和同行的人一起规划旅行。你可以检索全国景点、比较候选方案、安排每天的交通和住宿，再邀请成员共同编辑，检查预算和时间冲突。

**第一次体验**可以直接用本地文件保存行程，无需 MySQL 或外部 API 密钥。日常运行默认使用 MySQL。

[快速开始](#快速开始) · [MySQL 配置](#mysql-配置与升级) · [开发检查](#开发检查) · [文档导航](#文档导航)

## 快速开始

准备 **JDK 21、Maven（推荐 3.9）、Node.js 24 和 npm**。Maven 会自动构建网页并打包到服务端 JAR 中，无需单独启动前端。

在项目根目录打开 PowerShell 7，依次执行以下命令。第一条构建成功后再运行第二条。

```powershell
mvn -pl travel-server -am package -DskipTests
java -jar travel-server/target/travel-server-0.1.0-SNAPSHOT.jar --travel.persistence=json
```

保持终端运行，打开 [免登录演示](http://localhost:8080/demo) 、[首页](http://localhost:8080/) 或 [登录页](http://localhost:8080/login)。如果网页打不开，先查看 [服务状态](http://localhost:8080/api/health)。端口被占用时，在启动命令末尾加上 `--server.port=18080`，访问地址也改用 `18080`。

### 创建第一份行程

1. 注册并登录，进入 [行程工作台](http://localhost:8080/planner)，创建行程，填写目的地、日期、人数和预算。
2. 搜索景点，添加每日安排、交通和住宿。需要一起讨论时，邀请同行成员加入。
3. 查看预算和时间冲突提示，调整后导出行程。使用智能规划时，生成的草案需要确认保存才会成为正式行程。

按 `Ctrl+C` 停止服务。JSON 模式下，数据默认保存在 `data/`，重启时继续使用同一条启动命令。切换到 MySQL 不会自动导入这些记录。

## MySQL 配置与升级

已有可用的 JSON 服务时，先停止服务。首次使用 MySQL 按以下步骤操作。

1. 安装 MySQL 8.0+，从项目根目录进入 MySQL 客户端，执行 `SOURCE sql/travel_assistant.sql;` [初始化数据库](sql/travel_assistant.sql)。
2. 将 [.env.example](.env.example) 复制为 `.env`，填写 `SPRING_DATASOURCE_USERNAME` 和 `SPRING_DATASOURCE_PASSWORD`。默认连接本机 `3306/travel_assistant`，其他地址请修改 `SPRING_DATASOURCE_URL`。已有 `.env` 时直接编辑，避免覆盖。
3. 完成上面的 Maven 构建后，Windows 双击 [run-server.bat](tools/run-server.bat)，Bash 环境运行 `bash tools/run-server.sh`。脚本会读取 `.env`，直接运行 `java -jar` 时需自行设置环境变量。

## 可选功能

| 想使用的功能 | 操作 |
| --- | --- |
| 智能对话 | 在 `.env` 中填写 `DEEPSEEK_API_KEY` |
| 高德地图查询 | 工作台底图需要静态地图权限。填写 `AMAP_API_KEY`，启动脚本会将其映射为 `AMAP_KEY` |
| 中文攻略 PDF | 用 `TRAVEL_PDF_FONT` 指定服务端可读的中文 TTF 字体 |
| 控制台 | Windows 双击 [run-client.bat](run-client.bat)，或运行 `.\run-client.bat attractions 杭州`。详见 [CLI 使用文档](docs/CLI使用文档.md) |
| 移动端 | 参考 [Flutter 客户端说明](travel-mobile/README.md) |

修改配置后重启服务。请勿提交 `.env`、真实密钥或用户数据。部署时按[部署说明](docs/部署说明.md)配置单实例服务。

> 景点资料可能过期。票价未知不代表免费，开放时间未知也不代表全天开放。演示订单不代表真实购票成功。

## 实景图鉴

仓库提供看点索引和 22 张开放许可示例图，覆盖 10 本相册、24 个看点（部分看点共用照片）。图片作者、原始页面和许可见 `data/spot-guides.json` 的 `credit`、`sourceUrl`、`licenseUrl`，也可在景区详情查看。示例照片沿用各自的许可。目录只展示本地已有照片的看点。

完整图库不随 Git 分发。如有本地备份，将 `data/spot-images/` 复制到同名目录后重启后端。也可在安装了 requests 和 Pillow 的 Python 3.10+ 环境运行 `python3 tools/kb/spot_photos.py --restore`，按索引的原始图片链接补图。该操作需要联网，可能下载数 GB 文件，不调用地点搜索。下载前请确认符合各来源的使用条款。失效链接会计入缺图数，可重复运行。完成后重启后端。

## 首页视频库

未配置本地视频库时使用内置静音背景「云海日出」（[Mikhail Nilov / Pexels](https://www.pexels.com/video/sun-peeking-through-the-mountain-top-8415207/)）。个人授权的视频、海报和标志不随仓库分发。

首页每 5 秒检查一次 `data/home-films/`，页面回到前台时也会检查。文件名按字典序排列，建议使用两位序号和简短地名，例如 `01-贡嘎雪山.mp4`。文件名主体可用中英文、数字、空格、下划线和短横线。使用浏览器可播放的 H.264 MP4，先在其他目录转码完成，再放入库中。可配同名首帧 `01-贡嘎雪山.jpg` 和轮盘缩略图 `01-贡嘎雪山.thumb.jpg`。

目录内的播放文件可由游客读取。仅放有权展示的成片，原片、授权文件、下载信息与账号资料留在库外。影视飓风素材的 `credits.json` 使用文件名到官方素材编号的映射，例如 `{"01-贡嘎雪山.mp4":"m-000125964444551745536"}`。此目录由 Git 忽略。

## 开发检查

以下命令在项目根目录执行。Windows 下重新打包前请先停止正在运行的 JAR。

| 任务 | 命令 |
| --- | --- |
| 单独开发网页 | 先启动后端，再运行 `npm --prefix travel-web run dev` |
| 格式化服务端 Java 代码 | `mvn -pl travel-server spotless:apply` |
| 只检查格式（CI 同步执行） | `mvn -pl travel-server spotless:check` |
| 构建并验证服务端和客户端 | `mvn clean verify` |
| 完整检查，含知识库和 HTTP 回归 | `bash tools/gate.sh`，需 Bash 和 Python 3.10+ |

服务端和测试代码使用 Spotless 的 Google Java Format（AOSP 风格，4 空格缩进）。条件和循环体使用大括号。前端开发服务默认代理到 `http://127.0.0.1:8080`，可通过 `TRAVEL_WEB_API_URL` 修改。

<details>
<summary>维护全国景点数据</summary>

编辑前运行 `python -B tools/kb_shards.py --check` 检查一致性。只修改 [按省分片的源数据](data/attractions/)，再运行 `python -B tools/kb_shards.py --sync` 更新主库和运行索引。北京、上海、深圳为重点核验城市，检索范围覆盖全国。

详见[知识库维护流程](docs/知识库架构与周更工作流.md)、[当前核验清单](reports/current/)和[来源证据](reports/evidence/)。

</details>

## 文档导航

- **了解项目** · [需求文档](docs/需求文档.md) · [架构设计](docs/架构设计.md) · [数据库设计](docs/数据库设计.md)
- **开发联调** · [REST 接口](docs/服务端REST接口文档.md) · [Agent 接入规范](docs/Agent接入规范.md) · [多 Agent 投票](docs/多Agent方案投票编排设计.md)
- **团队协作** · [协作规则](AGENTS.md) · [开发日志](docs/开发日志/) · [全部文档](docs/)

本项目采用 [MIT 许可证](LICENSE)。
