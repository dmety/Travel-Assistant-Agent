# 出逃计划 · 旅游助手

当前版本聚焦武汉旅游规划，其他城市保留已有检索能力。你可以检索景点、比较候选方案、安排每天的交通和住宿，再邀请成员共同编辑，检查预算和时间冲突。

**第一次体验**可以直接用本地文件保存行程，无需 MySQL 或外部 API 密钥。日常运行默认使用 MySQL。

[快速开始](#快速开始) · [首页视频库](#首页视频库) · [MySQL 配置](#mysql-配置与升级) · [开发检查](#开发检查) · [文档导航](#文档导航)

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

拉取 [LI 分支](https://github.com/dmety/Travel-Assistant-Agent/tree/LI)，按上方快速开始构建。首次构建或启动前端开发服务时，Git 通过 HTTPS 自动下载[公开播放库](https://github.com/LiChengziaaa/Travel-Assistant-Playback)，无需接受邀请、登录 GitHub 或手动复制文件。首批 10 段静音 4K 播放版及配图约 286 MiB。

- 首页和登录页按窗口实际像素和设备能力选用原版、1080p 或 720p。首页持续掉帧时会在原进度降档，刷新页面后重新评估。播放接近片尾时只预载下一段，后台标签页会暂停。
- 旧影片缺少低分辨率版本时，首次同步会在本机用 FFmpeg 补齐。原始 10 段需额外约 78 MiB，生成期间会占用部分 CPU。开发和预览服务在后台处理，普通构建等待处理结束。缓存位于 `data/home-renditions/`，不写入公开库。已有播放库时也可以运行 `node tools/home-films.mjs renditions` 离线补齐（需本机已有 FFmpeg 和 ffprobe）。
- 开发和预览服务每 2 分钟同步一次。首页每 5 秒读取本地片单，切回页面也会刷新。下载期间可先看内置背景，至少两段影片就绪后会显示轮盘。
- 播放库独立存放在 `data/home-playback/`。首次下载完成前，后端仍可读取已有的 `data/home-films/`。两个目录不会合并，旧库不会被自动上传。
- 离线时保留本地影片，无影片时播放「云海日出」（[Mikhail Nilov / Pexels](https://www.pexels.com/video/sun-peeking-through-the-mountain-top-8415207/)）。CI 默认跳过同步，本机可设置 `TRAVEL_FILMS_SYNC=off` 关闭自动同步和投递。
- 单独的 JAR 不含播放库。换机器部署时，在项目根目录同步播放库，或把 `home-playback/` 中的播放文件和署名一同复制到目标数据目录。复制旧片库后，在目标机器上重新生成本地播放版。后端运行时无需连接 GitHub。

### 只看到云海日出，没有轮盘

更新到最新的 LI 分支，重新构建并重启后端和前端。确认 Git 可访问 GitHub，等待首次下载完成。也可在项目根目录运行 `node tools/home-films.mjs sync` 立即同步。若[本地片单](http://127.0.0.1:8080/api/attractions/home-films)返回 `[]`，检查前后端是否从同一个项目读取数据。自定义 `TRAVEL_DATA_DIR` 时请使用同一绝对路径。

### 拖入视频公开上传

**任何人都能下载公开的播放版。** 仅向[视频公开上传](./视频公开上传/)投递可以公开分发的 MP4 或 MOV。上传需要播放库写权限和本机 Git 登录。旧的 `视频自动上传/` 目录已停用，不会迁移其中的文件。

需要上传的开发者请用受邀的 GitHub 账号打开[写入邀请](https://github.com/LiChengziaaa/Travel-Assistant-Playback/invitations)。如果显示 404，先核对浏览器右上角的 GitHub 用户名，再从该账号收到的邀请邮件进入。只看视频请直接启动项目。

前端开发或预览服务启动后自动处理投递文件。可以一次放多段，服务关闭时放入的文件会在下次启动时处理。单独运行 JAR、构建或 CI 时不会自动上传。

- 上传或补齐播放版会优先使用本机可用的 FFmpeg 和 ffprobe。缺少的工具会自动从 [ffmpeg-static 固定版本](https://github.com/eugeneware/ffmpeg-static/releases/tag/b6.1.1) 下载，校验 SHA-256 后放入当前用户的缓存。无需管理员权限或修改 PATH。macOS 和 Linux 支持 x64 与 ARM64，Windows 使用 x64 版本。首次下载需要能访问 GitHub，失败会保留原片并重试。只浏览已部署的网站无需下载工具。
- 只扫描文件夹第一层。建议按 `11-洱海.mp4` 命名，支持 H.264 和 H.265。文件稳定至少 6 秒后，工具生成静音 H.264 MP4、封面和轮播缩略图。对分辨率较高的视频，还会按需生成同名的 `.1080.mp4` 和 `.720.mp4` 文件，连同主片一起上传。低分辨率素材不会被放大。每个文件须小于 100 MiB。
- 成功后原片移到本机的 `已上传`。公开播放库仅接收播放版和配图，其他开发机通常在两分钟内同步。运行中站点的访客能播放这些影片。
- 重名、格式不支持或成片过大时，原片移到 `需处理` 下对应的原因目录。修正后拖回顶层即可。断网或暂时无法上传时保留原片，每两分钟重试。排查时查看前端终端提示。

如需主动替换同名视频，使用 `node tools/home-films.mjs upload --public --replace "11-洱海.mp4"`。带影视飓风署名的成片可放在投递文件夹外，用 `node tools/home-films.mjs upload --public --source m-12345 "11-洱海.mp4"` 指定实际素材编号。替换时省略 `--source` 会清除旧署名。账号资料和下载凭据请留在库外。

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
<summary>维护景点数据（当前聚焦武汉）</summary>

编辑前运行 `python -B tools/kb_shards.py --check` 检查一致性。只修改 [按省分片的源数据](data/attractions/)，再运行 `python -B tools/kb_shards.py --sync` 更新主库和运行索引。当前只对武汉开展资料补全、语义增强和推荐质量验收。其他城市保留已有检索能力。

详见[知识库维护流程](docs/知识库架构与周更工作流.md)、[当前核验清单](reports/current/)和[来源证据](reports/evidence/)。

</details>

## 文档导航

- **了解项目** · [需求文档](docs/需求文档.md) · [架构设计](docs/架构设计.md) · [数据库设计](docs/数据库设计.md)
- **开发联调** · [REST 接口](docs/服务端REST接口文档.md) · [Agent 接入规范](docs/Agent接入规范.md) · [多 Agent 投票](docs/多Agent方案投票编排设计.md)
- **团队协作** · [协作规则](AGENTS.md) · [开发日志](docs/开发日志/) · [全部文档](docs/)

本项目采用 [MIT 许可证](LICENSE)。
