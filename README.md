# Sbx Native

本仓库提供不同运行环境的 sing-box 启动器，用于部署 VMess Ws + Argo、VLESS Reality、Hysteria2、TUIC、AnyTLS、SOCKS5 等代理。

各版本加载组件的方式不同：

| 环境 | 加载方式 |
| --- | --- |
| Java | **子进程** —— 下载编译好的可执行文件（`*-bin.gz`），用 `ProcessBuilder` 启动 |
| Node.js / Python | **进程内** —— 通过 koffi / ctypes 加载共享库（`.so`） |

Java 版改用子进程是为了兼容 **JDK ≥ 25**：Go 运行时和 JVM 在同一进程内会争抢信号处理，
导致 `SIGILL`；拆成独立进程后互不干扰。Node / Python 没有 JVM，不受影响。

请选择对应环境查看说明：

| 环境 | 说明文档 | 入口文件 |
| --- | --- | --- |
| Java | [JAVA.md](JAVA.md) | [java/src/main/java/dev/sbxnative/App.java](java/src/main/java/dev/sbxnative/App.java) |
| Node.js | [NODE.md](NODE.md) | [nodejs/index.js](nodejs/index.js) |
| Python | [PYTHON.md](PYTHON.md) | [python/app.py](python/app.py) |

## 环境变量

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `UPLOAD_URL` | 空 | Merge-sub 上传地址。填写后可上传订阅或节点。 |
| `PROJECT_URL` | 空 | 项目公网 URL。用于上传订阅和自动保活。 |
| `AUTO_ACCESS` | `false` | 设置为 `true` 时向保活服务提交 `PROJECT_URL`。 |
| `YT_WARPOUT` | `false` | 设置为 `true` 时强制 YouTube 走 WARP 出站规则。 |
| `FILE_PATH` |      | 运行目录，存放动态库、配置、订阅和临时文件。 |
| `SUB_PATH` | `sub` | 订阅token，例如 `/sub`。 |
| `UUID` | `0a6568ff-ea3c-4271-9020-450560e10d63` | 节点 UUID。建议自行修改。 |
| `NEZHA_SERVER` | 空 | 哪吒面板地址。v1：`nezha.xxx.com:8008` v0: `nezha.xxx.com` |
| `NEZHA_PORT` | 空 | 哪吒 v0 agent 端口；v1 留空。 |
| `NEZHA_KEY` | 空 | 哪吒 v1 的 `NZ_CLIENT_SECRET` 或 v0 agent 密钥。 |
| `KOMARI_SERVER` | 空 | komari 面板地址，例如 `https://komari.example.com`。 |
| `KOMARI_TOKEN` | 空 | komari 面板「添加客户端」生成的 agent token。 |
| `KOMARI_INTERVAL` | `3` | 采集上报间隔（秒）。 |
| `KOMARI_MONTH_ROTATE` | `1` | **每月几号**重置流量统计，填 `2` 就是每月 2 号；填 `0` 关闭。 |
| `KOMARI_IGNORE_UNSAFE_CERT` | `1` | 忽略面板证书错误，`1` 开启 / `0` 关闭（面板自签证书时保持 `1`）。 |
| `KOMARI_DISABLE_AUTO_UPDATE` | `1` | `1` = 禁用 agent 自更新（推荐），`0` = 允许。 |
| `KOMARI_DISABLE_WEB_SSH` | `false` | 禁用面板下发的 web ssh / 远程执行通道。 |
| `ARGO_DOMAIN` | 空 | Cloudflare 固定隧道域名。为空时使用临时隧道。 |
| `ARGO_AUTH` | 空 | Cloudflare tunnel token 或 TunnelSecret JSON。 |
| `ARGO_PORT` | `8001` | Argo隧道端口，使用token需在cloudflare里设置一致 |
| `S5_PORT` | 空 | SOCKS5 入站端口。为空不启用。 |
| `TUIC_PORT` | 空 | TUIC 入站端口。为空不启用。 |
| `HY2_PORT` | 空 | Hysteria2 入站端口。为空不启用。 |
| `ANYTLS_PORT` | 空 | AnyTLS 入站端口。为空不启用。 |
| `REALITY_PORT` | 空 | VLESS Reality 入站端口。为空不启用。 |
| `CFIP` | `saas.sin.fan` | VMess Argo 节点中的优选域名或 IP。 |
| `CFPORT` | `443` | `CFIP` 对应端口。 |
| `PORT` | `3000` | HTTP 订阅服务监听端口。 |
| `NAME` | 空 | 节点名称前缀。 |
| `CHAT_ID` | 空 | Telegram chat id。 |
| `BOT_TOKEN` | 空 | Telegram bot token。`CHAT_ID` 和 `BOT_TOKEN` 都存在才推送。 |
| `DISABLE_ARGO` | `false` | 设置为 `true` 时禁用 Argo |
| `RENEW` | `false` | 设为 `true` 时在启动后运行运行目录下的 `renew.sh`（需文件存在），默认不调用。 |
| `DSHOW_LOG` | `true` | 设置为 `no` 或 false 时禁用log输出 |
| **高级 / 可选覆盖** | | 一般不用动，只在自建镜像或需要精细配置时使用 |
| `SO_BASE_URL` | sbx-native-so Releases | 所有 so 的下载基地址；可整体指向镜像/加速站，单独覆盖时以下两个变量优先。 |
| `NEZHA_LIB_URL` | 继承 `SO_BASE_URL` | 单独覆盖 nezha so 的下载基地址。 |
| `KOMARI_LIB_URL` | 继承 `SO_BASE_URL` | 单独覆盖 ko.so 下载地址（默认按架构取 `ko.so` / `ko-arm64.so`）。 |
| `SINGBOX_LOG_LEVEL` | `fatal` | sing-box 自身的日志级别；`fatal` 屏蔽 error 级（含 socks 认证失败扫描），排查问题时可临时设为 `error`。 |
| `KOMARI_CONFIG` | 空 | 指向 komari-agent 的 **JSON** 配置文件；填了会忽略常规 `KOMARI_*` 参数。 |

## komari 配置文件模式（KOMARI_CONFIG）

`KOMARI_CONFIG` 指向一个 komari-agent 原生的 **JSON** 配置文件，等价于直接运行
`komari-agent --config <文件>`。填了它之后，上面那组 `KOMARI_*` 参数全部被忽略
（`KOMARI_LIB_URL` 除外，那是下载地址），并且**只填它一个就能启用 komari**，
不再要求 `KOMARI_SERVER` + `KOMARI_TOKEN`。

触发方式：

```bash
KOMARI_CONFIG=/data/komari.json
```

文件内容（JSON，不是 YAML）：

```json
{
  "endpoint": "https://komari.example.com",
  "token": "<面板「添加客户端」生成的 agent token>",
  "interval": 3,
  "month_rotate": 1,
  "disable_auto_update": true,
  "ignore_unsafe_cert": true,
  "include_nics": "eth0",
  "enable_gpu": false
}
```

常用字段（与上游 `komari-agent --config` 完全一致）：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `endpoint` | string | 面板地址，**需写完整 URL**（此模式不做 `https://` 自动补全） |
| `token` | string | 面板生成的 agent token |
| `interval` | number | 采集上报间隔（秒），默认 3 |
| `month_rotate` | int | 每月几号重置流量统计，`0` 关闭 |
| `disable_auto_update` | bool | 禁用 agent 自更新（本封装强制为 true） |
| `ignore_unsafe_cert` | bool | 忽略面板证书错误 |
| `disable_web_ssh` | bool | 禁用面板下发的 web ssh / 远程执行 |
| `include_nics` / `exclude_nics` | string | 只统计 / 排除的网卡，逗号分隔 |
| `include_mountpoints` | string | 只统计的挂载点，分号分隔 |
| `custom_dns` | string | 自定义 DNS，如 `8.8.8.8` |
| `enable_gpu` / `temperature` | bool | 启用 GPU / 温度监控 |
| `max_retries` / `reconnect_interval` | int | 连接重试次数 / 重连间隔（秒） |

注意：

- 文件必须真实存在于运行容器内（自己挂载或写入），路径写错会 `preRun failed` 并跳过该探针；
- 填 `KOMARI_CONFIG` 后，`KOMARI_SERVER` / `KOMARI_TOKEN` / `KOMARI_INTERVAL` / `KOMARI_MONTH_ROTATE` 等都不再生效；
- 一般场景不需要它，用 `KOMARI_SERVER` + `KOMARI_TOKEN` 两行就够了。

## 探针启用规则

哪吒与 komari 是两条**互相独立**的判定，填了哪个就启用哪个：

| 填写的变量 | 启用的探针 |
| --- | --- |
| `NEZHA_SERVER` + `NEZHA_KEY`（`NEZHA_PORT` 留空） | 哪吒 v1（`nz-v1.so` + config 文件模式） |
| `NEZHA_SERVER` + `NEZHA_KEY` + `NEZHA_PORT` | 哪吒 v0（`nz-v0.so` + 参数模式，本仓库自编，见下） |
| `KOMARI_SERVER` + `KOMARI_TOKEN` | komari（`ko.so` + 参数模式） |
| `KOMARI_CONFIG`（指向 JSON 配置文件） | komari（配置文件模式） |
| 两个都填 | 两个同时启用 |
| 都不填，或只填了一半 | 不启用，日志会写明跳过原因 |

- 某个探针的 `.so` 拿不到，只跳过它自己，不影响另一个探针，也不影响 sing-box / argo 主链路。
- 例：只填 `KOMARI_SERVER` + `KOMARI_TOKEN` → 只起 komari，日志出现 `NEZHA variable is empty, skipping nezha-agent`。

## 组件来源

所有组件都由独立的 [sbx-native-so](https://github.com/jyucoeng/sbx-native-so) 仓库构建，
不依赖第三方分发站。地址形如：

```text
https://github.com/jyucoeng/sbx-native-so/releases/latest/download/<资产名>
```

`SO_BASE_URL` 可以把基地址整体指向自己的镜像/加速站。

### Java 版：可执行文件（子进程）

| 组件 | 资产（amd64 / arm64） | 版本 |
| --- | --- | --- |
| `sbx` | `sbx-bin.gz` / `sbx-bin-arm64.gz` | sing-box **1.13.14** |
| `bot` | `bot-bin.gz` / `bot-bin-arm64.gz` | cloudflared **2026.12.0** |
| `nz` | `nz-bin.gz` / `nz-bin-arm64.gz` | nezhahq/agent **2.5.2**（v1）/ **0.18.5**（v0） |
| `ko` | `ko-bin.gz` / `ko-bin-arm64.gz` | komari-agent **1.6.20** |

下载后 gzip 解压、`chmod +x`，直接作为子进程运行：

```text
sbx run -c config.json -D <runtime-dir> --disable-color
bot tunnel --edge-ip-version auto --no-autoupdate --loglevel error --protocol http2 run --token <token>
nz  -c config.yaml
ko  -e https://<panel> -t <token> -i 3.0 --month-rotate 1 -u --disable-auto-update
```

### Node / Python 版：共享库（进程内）

| 架构 | 哪吒 v1 | 哪吒 v0 | komari |
| --- | --- | --- | --- |
| amd64 | `nz-v1.so` | `nz-v0.so` | `ko.so` |
| arm64 | `nz-v1-arm64.so` | `nz-v0-arm64.so` | `ko-arm64.so` |

主链路同理：`sbx.so`（sing-box 1.13.14）/ `bot.so`（cloudflared 2026.12.0），各带 `-arm64`。
`NEZHA_LIB_URL` / `KOMARI_LIB_URL` 都有默认值，只在自建镜像时才需要覆盖。

### 关于哪吒 v0

上游分发站的 `agent.so` 是把 v0 agent 整包编成 c-shared，但**没有 `//export` 入口**——
`dlopen` 能成功，`dlsym("StartNezhaAgent")` 拿不到，直接调用会崩掉宿主进程。

本仓库的构建方式是：把导出文件注入上游 v0.18.5 源码的 `cmd/agent/`，不改上游任何一行。
Node / Python 用它的 `.so`，Java 用它的可执行文件。

## 启动输出

Java 主进程默认只输出这些（`SHOW_LOG` 默认关闭）：

```text
web is running
bot is running
php is running              # 仅启用哪吒 v0 时
nz-agent is running         # 仅启用哪吒 v1 时
ko-agent is running
ARGO_DOMAIN: <域名>
<base64 订阅>
Logs will be deleted in 45 seconds, you can copy the above nodes
<FILE_PATH>/sub.txt saved successfully
（45 秒后清屏）
```

子进程（`sbx` / `bot` / `nz` / `ko`）的输出**不再打到容器日志**，而是写入运行目录下的日志文件：

| 文件 | 内容 |
| --- | --- |
| `<FILE_PATH>/sbx.log` | sing-box 输出（默认 `fatal` 级别，基本为空） |
| `<FILE_PATH>/bot.log` | cloudflared 输出（固定隧道为 `--loglevel error`） |
| `<FILE_PATH>/nz.log` | 哪吒 agent 输出（连接、上报、重连） |
| `<FILE_PATH>/ko.log` | komari agent 输出（连接、上报、认证失败） |

每次启动会**覆盖**对应文件。排查时直接看这些文件即可：

```bash
tail -f <FILE_PATH>/ko.log
tail -f <FILE_PATH>/nz.log
```

`SHOW_LOG=yes` 恢复 Java 侧的常规日志；`SINGBOX_LOG_LEVEL` 控制 sing-box 自身日志级别。

## JDK 25 兼容性

**Java 版在 JDK 25 下可正常工作** —— 各组件以子进程方式运行，Go 运行时不在 JVM 里。

历史背景：早期版本通过 JNA 在 JVM 进程内加载 Go 共享库，JDK 25 会直接崩溃：

```text
# SIGILL (0x4) at pc=...
# Problematic frame:
# C  [bot.so+...]  x_cgo_sigaction+0x5
```

原因是 Go 运行时在 c-shared 初始化时安装信号处理器，与 JVM 的信号处理冲突。
改成子进程后两个 runtime 彻底隔离，问题消失。

Node / Python 版没有 JVM，不存在该问题。

## 目录结构

```text
.
├── java/
│   ├── pom.xml
│   └── src/main/java/dev/sbxnative/App.java
├── nodejs/
│   ├── index.js
│   └── package.json
├── python/
│   ├── app.py
│   └── requirements.txt
├── JAVA.md
├── NODE.md
├── PYTHON.md
└── README.md
```

## 简要说明

- 请先确认端口在部署平台开放并未被占用。
- sing-box版本由官方1.13.13正式版源码构建，公开透明，如有疑问，可以自行构建替换。
- Reality 会首次生成并持久化 `keypair.properties`，后续重启会复用同一对 key。
- HY2、TUIC、AnyTLS 会使用自签证书，客户端需要开启 `allow_insecure` 或等效选项。
- 请在符合当地法律法规和服务商规则的前提下使用。
