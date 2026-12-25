package dev.sbxnative;

import com.sun.jna.Function;
import com.sun.jna.NativeLibrary;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.BindException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;

public class App {
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Map<String, String> DOT_ENV = loadDotEnv();

    // 目标架构（决定 so 资产名）
    private static final String ARCH = detectArch();

    // 共享库所在的独立仓库（版本见其 Release 备注）
    private static final String RELEASE_SO_BASE =
            "https://github.com/jyucoeng/sbx-native-so/releases/latest/download";

    // ============================================================
    // 用户可自定义的环境变量（均支持 .env 或运行时环境变量覆盖）
    // ============================================================
    private static final String PROJECT_URL = env("PROJECT_URL", ""); // 项目地址，例如 https://example.com；开启自动保活时需要填写
    // ===== 节点上报到 sub_merge（对齐 singbox-tools 的 `sb report`）：节点内容变了才上报，没变不重复上传 =====
    private static final String REPORT_BASE = env("REPORT_BASE", ""); // 自己的 sub_merge 站点地址(https://github.com/jyucoeng/sub_merge)，例如 https://sub.example.com；留空不上报，写不写 https:// 都行
    private static final String REPORT_TOKEN = env("REPORT_TOKEN", ""); // sub_merge 后台生成的上报凭证 REPORT_TOKEN；主订阅 token 上报会被 401。勿在此填真实值，一律运行时注入
    private static final String REPORT_SOURCE = env("REPORT_SOURCE", "default"); // 上报来源名，同一台机器可用不同来源分多份上报，默认 default
    private static final int REPORT_MAX_ATTEMPTS = 3; // 上报失败最多尝试次数（含首次），3 次仍失败就放弃
    private static final int REPORT_RETRY_DELAY = 5; // 两次尝试之间的等待秒数
    private static final boolean AUTO_ACCESS = envBool("AUTO_ACCESS", false); // 是否开启自动保活，true 开启，false 关闭
    private static final boolean YT_WARPOUT = envBool("YT_WARPOUT", false); // 是否强制 YouTube 走 WARP 出站，true 开启，false 关闭
    private static final String FILE_PATH = env("FILE_PATH", ".tmp"); // 运行时文件存储路径，存放动态库、配置、订阅和临时文件
    private static final String SUB_PATH = env("SUB_PATH", "sub"); // 订阅路径的 token，例如 /sub
    private static final String UUID = env("UUID", ""); // 节点和哪吒 v1 使用的 UUID，建议自行生成一个唯一的。勿在此填真实值，一律运行时注入
    private static final String NEZHA_SERVER = env("NEZHA_SERVER", ""); // 哪吒面板地址；v1 格式 host:port，v0 格式 host。勿在此填真实值
    private static final String NEZHA_PORT = env("NEZHA_PORT", ""); // 哪吒 v0 的 agent 端口，v1 请留空
    private static final String NEZHA_KEY = env("NEZHA_KEY", ""); // 哪吒 v1 的 NZ_CLIENT_SECRET，v0 用 agent 密钥。勿在此填真实值，一律运行时注入
    private static final String KOMARI_SERVER = env("KOMARI_SERVER", ""); // komari 面板地址，例如 https://komari.example.com。勿在此填真实值
    private static final String KOMARI_TOKEN = env("KOMARI_TOKEN", ""); // komari 面板添加客户端后生成的 agent token。勿在此填真实值，一律运行时注入
    private static final double KOMARI_INTERVAL = envDouble("KOMARI_INTERVAL", 3); // 采集上报间隔（秒），默认 3
    private static final int KOMARI_MONTH_ROTATE = envInt("KOMARI_MONTH_ROTATE", 1); // 每月几号重置流量统计，默认 1 号，0 关闭
    private static final boolean KOMARI_IGNORE_UNSAFE_CERT = envBool("KOMARI_IGNORE_UNSAFE_CERT", true); // 忽略面板证书错误，1 开启 / 0 关闭
    private static final boolean KOMARI_DISABLE_AUTO_UPDATE = envBool("KOMARI_DISABLE_AUTO_UPDATE", true); // 1 禁用 agent 自更新（默认），0 允许
    private static final boolean KOMARI_DISABLE_WEB_SSH = envBool("KOMARI_DISABLE_WEB_SSH", false); // 禁用 web ssh / 远程执行，默认 false
    private static final String ARGO_DOMAIN = env("ARGO_DOMAIN", ""); // Cloudflare 固定隧道域名，留空使用临时隧道。勿在此填真实域名
    private static final String ARGO_AUTH = env("ARGO_AUTH", ""); // Cloudflare tunnel token 或 TunnelSecret JSON，留空使用临时隧道。勿在此填真实值，一律运行时注入
    private static final int ARGO_PORT = envInt("ARGO_PORT", 8001); // 隧道端口；使用固定隧道 token 时要和 Cloudflare 里设置的一致
    private static final String S5_PORT = env("S5_PORT", ""); // SOCKS5 入站端口，留空不启用
    private static final String TUIC_PORT = env("TUIC_PORT", ""); // TUIC 入站端口，留空不启用
    private static final String HY2_PORT = env("HY2_PORT", ""); // Hysteria2 入站端口，留空不启用
    private static final String ANYTLS_PORT = env("ANYTLS_PORT", ""); // AnyTLS 入站端口，留空不启用
    private static final String REALITY_PORT = env("REALITY_PORT", ""); // Reality 入站端口，留空不启用
    private static final String CFIP = env("CFIP", "saas.sin.fan"); // VMess Argo 节点中的优选域名或 IP
    private static final int CFPORT = envInt("CFPORT", 443); // CFIP 对应的端口
    private static final int PORT = envInt("PORT", 3000); // HTTP 订阅服务监听端口，用于提供订阅和前端伪装页
    private static final String NAME = env("NAME", "game-icehost-pl"); // 节点名称前缀；同时作为上报到 sub_merge 的机器名
    private static final String CHAT_ID = env("CHAT_ID", ""); // Telegram 机器人 chat id，与 BOT_TOKEN 都存在才推送。勿在此填真实值，一律运行时注入
    private static final String BOT_TOKEN = env("BOT_TOKEN", ""); // Telegram 机器人 token，与 CHAT_ID 都存在才推送。勿在此填真实值，一律运行时注入
    private static final boolean DISABLE_ARGO = envBool("DISABLE_ARGO", false); // 是否禁用 Argo 隧道，true 禁用，false 启用
    private static final boolean RENEW = envBool("RENEW", false); // 是否在启动时运行 renew.sh（要求文件存在），默认 false
    private static final String SINGBOX_LOG_LEVEL = env("SINGBOX_LOG_LEVEL", "fatal"); // sing-box 日志级别：fatal 屏蔽 error 级（如 socks 认证失败），排查时可设 error
    private static final boolean SHOW_LOG = !List.of("false", "disable", "no").contains(env("SHOW_LOG", "no").toLowerCase()); // 默认静默，SHOW_LOG=yes 才输出常规日志

    // ===== Pterodactyl-Browser Chrome（默认关闭，按需开启）=====
    private static final boolean CHROME_ENABLED = envBool("CHROME_ENABLED", false); // 是否部署 Chrome（true 执行下方 CHROME_SCRIPT_URL / CHROME_SCRIPT_PATH）
    private static final String CHROME_SCRIPT_URL = env("CHROME_SCRIPT_URL",
            "https://raw.githubusercontent.com/jyucoeng/Pterodactyl-Browser/main/chrome.sh"); // chrome 安装脚本地址
    private static final String CHROME_SCRIPT_PATH = env("CHROME_SCRIPT_PATH", ""); // 本地 chrome.sh 路径，非空时优先于 CHROME_SCRIPT_URL
    private static final String CHROME_ACTION = env("CHROME_ACTION", "start"); // 脚本动作：start / stop / restart / status
    private static final String CM_USER = env("CM_USER", "chromium"); // chrome 隧道的登录用户名（noVNC/Caddy Basic Auth），可自定义
    private static final String CM_PASS = env("CM_PASS", "g57ufdpwc2cr"); // chrome 隧道的登录密码（noVNC/Caddy Basic Auth），可运行时覆盖
    private static final String CM_PORT = env("CM_PORT", "3001"); // chrome 的隧道路由端口（Cloudflare 隧道映射到 noVNC 的对外访问端口，默认 3001）
    private static final String VNC_RES = env("VNC_RES", ""); // 竖屏分辨率，留空用 chrome.sh 默认 720x1280
    private static final String VNC_DEPTH = env("VNC_DEPTH", ""); // 色深，留空用 chrome.sh 默认 24

    // ===== 高级 / 可选覆盖：一般不用动，只在自建镜像或需要精细配置时使用 =====
    private static final String SO_BASE_URL = env("SO_BASE_URL", RELEASE_SO_BASE); // 所有 so 的下载基地址
    private static final String NEZHA_LIB_URL = env("NEZHA_LIB_URL", SO_BASE_URL); // 单独覆盖 nezha so 的下载基地址
    private static final String KOMARI_LIB_URL = env("KOMARI_LIB_URL",
            SO_BASE_URL + "/" + ("arm64".equals(ARCH) ? "ko-arm64.so" : "ko.so")); // 单独覆盖 ko.so 下载地址
    private static final String KOMARI_CONFIG = env("KOMARI_CONFIG", ""); // 指向 komari-agent 的 JSON 配置文件（填了会忽略常规 KOMARI_* 参数）


    // 状态行：不受 SHOW_LOG 影响，启动时固定输出
    private static void status(String line) {
        System.out.println(line);
    }

    private static void log(Object... args) {
        if (SHOW_LOG) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < args.length; i++) {
                if (i > 0) sb.append(' ');
                sb.append(args[i]);
            }
            System.out.println(sb);
        }
    }

    // ===================== 子进程模式 =====================
    // 直接运行编译好的二进制，不再通过 JNA 在 JVM 内加载 Go 共享库。

    private static String binAsset(String name) {
        return SO_BASE_URL + "/" + ("arm64".equals(ARCH) ? name + "-arm64" : name) + ".gz";
    }

    private static Path downloadBinary(String assetName, String localName) throws Exception {
        Path target = RUNTIME_DIR.resolve(localName);
        if (Files.exists(target)) {
            return target;
        }
        Files.createDirectories(RUNTIME_DIR);
        Path gz = RUNTIME_DIR.resolve(localName + ".gz");
        downloadTo(binAsset(assetName), gz);
        try (InputStream in = new GZIPInputStream(Files.newInputStream(gz))) {
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
        Files.deleteIfExists(gz);
        if (!target.toFile().setExecutable(true)) {
            throw new IOException("Failed to set executable: " + target);
        }
        return target;
    }

    private static void downloadTo(String url, Path target) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(10)).GET().build();
        HttpResponse<InputStream> response = HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("Failed to download " + url + ": HTTP " + response.statusCode());
        }
        try (InputStream in = response.body()) {
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static List<String> singboxArgs(Path bin) {
        return new ArrayList<>(List.of(
                bin.toString(), "run",
                "-c", SING_BOX_CONFIG_PATH.toString(),
                "-D", RUNTIME_DIR.toString(),
                "--disable-color"));
    }

    private static List<String> cloudflaredArgs(Path bin) {
        if (DISABLE_ARGO) return null;
        List<String> a = new ArrayList<>();
        a.add(bin.toString());
        if (!ARGO_AUTH.isEmpty() && !ARGO_DOMAIN.isEmpty()) {
            if (Pattern.matches("^[A-Za-z0-9=]{120,250}$", ARGO_AUTH)) {
                a.addAll(List.of("tunnel", "--edge-ip-version", "auto", "--no-autoupdate",
                        "--loglevel", "error", "--protocol", "http2", "run", "--token", ARGO_AUTH));
                return a;
            }
            if (ARGO_AUTH.contains("TunnelSecret")) {
                a.addAll(List.of("tunnel", "--edge-ip-version", "auto", "--loglevel", "error",
                        "--config", RUNTIME_DIR.resolve("tunnel.yml").toString(), "run"));
                return a;
            }
        }
        a.addAll(List.of("tunnel", "--edge-ip-version", "auto", "--no-autoupdate", "--protocol", "http2",
                "--logfile", BOOT_LOG_PATH.toString(), "--loglevel", "info", "--url", "http://localhost:" + ARGO_PORT));
        return a;
    }

    private static List<String> nezhaV1Args(Path bin) {
        return new ArrayList<>(List.of(bin.toString(), "-c", NEZHA_CONFIG_PATH.toString()));
    }

    private static List<String> nezhaV0Args(Path bin) {
        List<String> a = new ArrayList<>(List.of(bin.toString(),
                "-s", NEZHA_SERVER + ":" + NEZHA_PORT, "-p", NEZHA_KEY,
                "--disable-auto-update", "--report-delay", "4", "--skip-conn", "--skip-procs"));
        if (List.of("443", "8443", "2096", "2087", "2083", "2053").contains(NEZHA_PORT)) {
            a.add("--tls");
        }
        return a;
    }

    private static List<String> komariArgs(Path bin) {
        List<String> a = new ArrayList<>();
        a.add(bin.toString());
        if (!KOMARI_CONFIG.isEmpty()) {
            a.add("--config");
            a.add(KOMARI_CONFIG);
            return a;
        }
        a.add("-e"); a.add(normalizeKomariServer(KOMARI_SERVER));
        a.add("-t"); a.add(KOMARI_TOKEN);
        a.add("-i"); a.add(String.valueOf(KOMARI_INTERVAL));
        a.add("--month-rotate"); a.add(String.valueOf(KOMARI_MONTH_ROTATE));
        if (KOMARI_IGNORE_UNSAFE_CERT) a.add("-u");
        if (KOMARI_DISABLE_AUTO_UPDATE) a.add("--disable-auto-update");
        if (KOMARI_DISABLE_WEB_SSH) a.add("--disable-web-ssh");
        return a;
    }

    private static class ProcessService {
        private final String name;
        private final List<String> command;
        private Process process;

        ProcessService(String name, List<String> command) {
            this.name = name;
            this.command = command;
        }

        void start() throws IOException {
            // 子进程日志写入 .tmp/<name>.log（每次启动覆盖），避免刷屏到容器日志
            Path logFile = RUNTIME_DIR.resolve(name + ".log");
            Files.createDirectories(RUNTIME_DIR);
            ProcessBuilder pb = new ProcessBuilder(command);
            pb.redirectErrorStream(true);
            pb.redirectOutput(logFile.toFile());
            process = pb.start();
        }

        void stop() {
            if (process != null && process.isAlive()) {
                process.destroy();
                try {
                    if (!process.waitFor(5, TimeUnit.SECONDS)) {
                        process.destroyForcibly();
                    }
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static final Path ROOT = Path.of("").toAbsolutePath();
    private static final Path RUNTIME_DIR = ROOT.resolve(FILE_PATH).normalize();
    private static final Path SING_BOX_CONFIG_PATH = RUNTIME_DIR.resolve("config.json");
    private static final Path NEZHA_CONFIG_PATH = RUNTIME_DIR.resolve("config.yaml");
    private static final Path BOOT_LOG_PATH = RUNTIME_DIR.resolve("boot.log");
    private static final Path SUB_FILE_PATH = RUNTIME_DIR.resolve("sub.txt");
    private static final Path LIST_FILE_PATH = RUNTIME_DIR.resolve("list.txt");
    private static final Path INDEX_FILE_PATH = ROOT.resolve("index.html").normalize();
    private static final Path KEYPAIR_PATH = RUNTIME_DIR.resolve("keypair.properties");
    private static final Path REPORT_STATE_PATH = RUNTIME_DIR.resolve("report.state");
    private static final int REPORT_MAX_BODY = 512 * 1024; // sub_merge 单次上报 body（base64 文本）上限
    private static final String SUBSCRIBE_PATH = "/" + SUB_PATH.replaceFirst("^/+", "");

    private static String privateKey = "";
    private static String publicKey = "";

    public static void main(String[] args) throws Exception {
        startServer();
    }

    private static void startServer() throws Exception {
        Files.createDirectories(RUNTIME_DIR);
        cleanupOldFiles();
        argoType();

        Path singBoxBin = downloadBinary("sbx-bin", "sbx");
        Path cloudflaredBin = null;
        Path nezhaBin = null;
        Path nezhaV0Bin = null;
        Path komariBin = null;

        if (!DISABLE_ARGO) {
            try {
                cloudflaredBin = downloadBinary("bot-bin", "bot");
            } catch (Exception e) {
                log("bot binary unavailable, skipping cloudflared: " + e.getMessage());
            }
        }
        // nezha：v0 = 填了 PORT；v1 = 只填 SERVER+KEY
        if (!NEZHA_SERVER.isEmpty() && !NEZHA_KEY.isEmpty()) {
            try {
                if (!NEZHA_PORT.isEmpty()) {
                    nezhaV0Bin = downloadBinary("nz-bin", "nz");
                } else {
                    nezhaBin = downloadBinary("nz-bin", "nz");
                }
            } catch (Exception e) {
                log("nezha binary unavailable, skipping nezha-agent: " + e.getMessage());
            }
        } else {
            log("NEZHA variable is empty, skipping");
        }
        // komari：填 SERVER+TOKEN，或直接给配置文件路径
        if ((!KOMARI_SERVER.isEmpty() && !KOMARI_TOKEN.isEmpty()) || !KOMARI_CONFIG.isEmpty()) {
            try {
                komariBin = downloadBinary("ko-bin", "ko");
            } catch (Exception e) {
                log("ko binary unavailable, skipping ko-agent: " + e.getMessage());
            }
        } else {
            log("KOMARI variable is empty, skipping komari-agent");
        }

        if (isValidPort(REALITY_PORT)) {
            generateOrLoadKeypair();
        }

        Path certPath = RUNTIME_DIR.resolve("cert.pem");
        Path keyPath = RUNTIME_DIR.resolve("private.key");
        if (isValidPort(HY2_PORT) || isValidPort(TUIC_PORT) || isValidPort(ANYTLS_PORT)) {
            ensureTlsCertificates(certPath, keyPath);
        }

        if (!NEZHA_SERVER.isEmpty() && !NEZHA_KEY.isEmpty() && NEZHA_PORT.isEmpty()) {
            generateNezhaConfig();
        }

        Files.writeString(SING_BOX_CONFIG_PATH, toJson(generateSingBoxConfig(certPath.toString(), keyPath.toString())), StandardCharsets.UTF_8);

        List<ProcessService> services = new ArrayList<>();
        services.add(new ProcessService("sing-box", singboxArgs(singBoxBin)));
        if (cloudflaredBin != null) {
            List<String> cfArgs = cloudflaredArgs(cloudflaredBin);
            if (cfArgs != null) {
                services.add(new ProcessService("cloudflared", cfArgs));
            }
        }
        if (nezhaBin != null) {
            services.add(new ProcessService("nezha-agent", nezhaV1Args(nezhaBin)));
        } else if (nezhaV0Bin != null) {
            services.add(new ProcessService("nezha-agent", nezhaV0Args(nezhaV0Bin)));
        }
        if (komariBin != null) {
            services.add(new ProcessService("komari-agent", komariArgs(komariBin)));
        }

        Runtime.getRuntime().addShutdownHook(new Thread(() -> stopAll(services), "shutdown-hook"));
        for (ProcessService service : services) {
            service.start();
        }
        startRenewScript();
        startChromeScript();

        sleep(1000);
        status("web is running");
        if (cloudflaredBin != null) status("bot is running");
        if (nezhaV0Bin != null) status("php is running");
        if (nezhaBin != null) status("nz-agent is running");
        if (komariBin != null) status("ko-agent is running");

        sleep(5000);
        String argoDomain = extractDomain().orElse(null);
        String subText = generateLinks(argoDomain);
        startHttpServer(subText, PORT);

        sendTelegram();
        startNodeReport();

        Thread cleanupThread = new Thread(() -> {
            // 计时从「上报出最终结果」之后开始（本线程在上报返回后才创建）：结果那行与节点链接一起，
            // 45 秒到点被 clearConsole 带走
            sleep(45000);
            cleanupFiles(true);
            clearConsole();
            System.out.println("App is running");
            log("Thank you for using this script, enjoy!");
        }, "delayed-cleanup");
        cleanupThread.setDaemon(true);
        cleanupThread.start();

        // 保活提交有 30 秒超时，放在清屏计时启动之后，免得把「上报结果后 45 秒」的窗口整体推后
        addVisitTask();

        new CountDownLatch(1).await();
    }

    // 可选：运行目录存在 renew.sh 时后台启动它（自动续期），输出直接混入本进程日志
    private static void startRenewScript() {
        if (!RENEW) return;
        Path script = ROOT.resolve("renew.sh");
        if (!Files.exists(script)) {
            log("renew.sh not found, skipping");
            return;
        }
        try {
            Process renew = new ProcessBuilder("bash", script.toString())
                    .directory(ROOT.toFile())
                    .inheritIO()
                    .start();
            log("renew.sh started (auto renew)");
            Runtime.getRuntime().addShutdownHook(new Thread(renew::destroy, "renew-shutdown"));
        } catch (Exception e) {
            log("renew.sh failed to start: " + e.getMessage());
        }
    }

    // 可选：CHROME_ENABLED=true 时下载/执行 Pterodactyl-Browser 的 chrome.sh（默认关闭）
    private static void startChromeScript() {
        if (!CHROME_ENABLED) {
            log("CHROME_ENABLED=false, skipping chrome.sh");
            return;
        }
        Path script;
        try {
            if (!CHROME_SCRIPT_PATH.isEmpty()) {
                script = Path.of(CHROME_SCRIPT_PATH).toAbsolutePath().normalize();
                if (!Files.isRegularFile(script)) {
                    log("CHROME_SCRIPT_PATH not found: " + script);
                    return;
                }
            } else {
                script = RUNTIME_DIR.resolve("chrome.sh");
                if (!Files.isRegularFile(script)) {
                    downloadTo(CHROME_SCRIPT_URL, script);
                }
            }
        } catch (Exception e) {
            log("chrome.sh prepare failed: " + e.getMessage());
            return;
        }
        try {
            List<String> command = new ArrayList<>();
            command.add("bash");
            command.add(script.toString());
            command.add(CHROME_ACTION);
            ProcessBuilder pb = new ProcessBuilder(command)
                    .directory(ROOT.toFile())
                    .redirectErrorStream(true);
            Map<String, String> env = pb.environment();
            // DOT_ENV 先铺底，再用显式变量覆盖（.env 里的 ARGO_AUTH 否则会被 chrome.sh 的 load_env 重新读走）
            DOT_ENV.forEach(env::putIfAbsent);
            if (!ARGO_AUTH.isEmpty()) env.put("ARGO_AUTH", ARGO_AUTH);
            if (!ARGO_DOMAIN.isEmpty()) env.put("ARGO_DOMAIN", ARGO_DOMAIN);
            if (!CM_PASS.isEmpty()) env.put("CM_PASS", CM_PASS);
            if (!CM_USER.isEmpty()) env.put("CM_USER", CM_USER);
            if (!CM_PORT.isEmpty()) env.put("CM_PORT", CM_PORT);
            if (!VNC_RES.isEmpty()) env.put("VNC_RES", VNC_RES);
            if (!VNC_DEPTH.isEmpty()) env.put("VNC_DEPTH", VNC_DEPTH);
            // chrome.sh 依赖 Pterodactyl 的 /home/container + proot Alpine 环境；
            // 未显式指定时按 alpineproot322.sh 的默认布局_PRESET 好，避免 proot 里找不到 runchrome_runit.sh
            Path prootDir = Path.of(env.getOrDefault("PROOT_DIR", "/home/container/.tmp/alpine"));
            Path prootTmp = Path.of(env.getOrDefault("PROOT_TMP_DIR", prootDir.resolve("tmps").toString()));
            Files.createDirectories(prootDir);
            Files.createDirectories(prootTmp);
            env.put("PROOT_DIR", prootDir.toString());
            env.put("PROOT_TMP_DIR", prootTmp.toString());
            Path hosts = prootTmp.resolve("hosts");
            if (!Files.exists(hosts)) Files.copy(Path.of("/etc/hosts"), hosts, StandardCopyOption.REPLACE_EXISTING);
            Process chrome = pb.start();
            Path chromeLog = RUNTIME_DIR.resolve("chrome.log");
            Thread drain = new Thread(() -> {
                try (InputStream in = chrome.getInputStream();
                     OutputStream out = Files.newOutputStream(chromeLog,
                             StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
                    in.transferTo(out);
                } catch (Exception ignored) {
                }
            }, "chrome-log-drain");
            drain.setDaemon(true);
            drain.start();
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                chrome.destroy();
                if ("start".equals(CHROME_ACTION) || "restart".equals(CHROME_ACTION)) {
                    try {
                        new ProcessBuilder("bash", script.toString(), "stop")
                                .directory(ROOT.toFile())
                                .inheritIO()
                                .start()
                                .waitFor(10, TimeUnit.SECONDS);
                    } catch (Exception ignored) {
                    }
                }
            }, "chrome-shutdown"));
            log("chrome.sh " + CHROME_ACTION + " started (CHROME_ENABLED=true)");
        } catch (Exception e) {
            log("chrome.sh failed to start: " + e.getMessage());
        }
    }

    private static void stopAll(List<ProcessService> services) {
        log("\nStopping all services...");
        for (int i = services.size() - 1; i >= 0; i--) {
            try {
                services.get(i).stop();
            } catch (Exception ignored) {
            }
        }
    }

    // 预检：共享库必须能加载且导出 Start/Stop 两个函数。
    // 上游分发的 agent.so（nezha v0）是整包 c-shared、没有 //export，
    // 直接交给 NativeService 会在启动阶段抛异常并带走整个进程。
    private static boolean canLoadService(Path libPath, String startSymbol, String stopSymbol) {
        try {
            NativeLibrary lib = NativeLibrary.getInstance(libPath.toString());
            lib.getFunction(startSymbol);
            lib.getFunction(stopSymbol);
            return true;
        } catch (Throwable e) {
            log("service check failed for " + libPath.getFileName() + ": " + e.getMessage());
            return false;
        }
    }

    private static class NativeService {
        private final String name;
        private final Path libPath;
        private final String startSymbol;
        private final String stopSymbol;
        private final String payload;
        private NativeLibrary library;
        private Function stopFunction;
        private boolean running;

        NativeService(String name, Path libPath, String startSymbol, String stopSymbol, String payload) {
            this.name = name;
            this.libPath = libPath;
            this.startSymbol = startSymbol;
            this.stopSymbol = stopSymbol;
            this.payload = payload == null ? "" : payload;
        }

        void start() {
            library = NativeLibrary.getInstance(libPath.toString());
            Function startFunction = library.getFunction(startSymbol);
            stopFunction = library.getFunction(stopSymbol);
            Thread thread = new Thread(() -> {
                try {
                    int code = startFunction.invokeInt(new Object[]{payload});
                    if (code != 0) {
                        log(name + " native service exited with code " + code);
                    }
                } catch (Exception e) {
                    log(name + " native service failed: " + e.getMessage());
                }
            }, name + "-thread");
            thread.setDaemon(true);
            thread.start();
            running = true;
        }

        void stop() {
            if (!running || stopFunction == null) return;
            try {
                int code = stopFunction.invokeInt(new Object[]{});
                running = false;
                log(name + " stopped with code " + code);
            } catch (Exception e) {
                log("Failed to stop " + name + ": " + e.getMessage());
            }
        }
    }

    private static void argoType() throws IOException {
        if (DISABLE_ARGO) {
            log("DISABLE_ARGO is set to true, disable argo tunnel");
            return;
        }
        if (ARGO_AUTH.isEmpty() || ARGO_DOMAIN.isEmpty()) {
            log("ARGO_DOMAIN or ARGO_AUTH variable is empty, use quick tunnel");
            return;
        }
        if (ARGO_AUTH.contains("TunnelSecret")) {
            Files.writeString(RUNTIME_DIR.resolve("tunnel.json"), ARGO_AUTH, StandardCharsets.UTF_8);
            String tunnelId = findJsonString(ARGO_AUTH, "TunnelID").orElse("");
            String yaml = "tunnel: " + tunnelId + "\n" +
                    "credentials-file: " + RUNTIME_DIR.resolve("tunnel.json") + "\n" +
                    "protocol: http2\n\n" +
                    "ingress:\n" +
                    "  - hostname: " + ARGO_DOMAIN + "\n" +
                    "    service: http://localhost:" + ARGO_PORT + "\n" +
                    "    originRequest:\n" +
                    "    noTLSVerify: true\n" +
                    "  - service: http_status:404\n";
            Files.writeString(RUNTIME_DIR.resolve("tunnel.yml"), yaml, StandardCharsets.UTF_8);
        } else {
            log("Using token connect to tunnel, please set " + ARGO_PORT + " in cloudflare");
        }
    }

    // Release 里的 so 资产名：amd64 用 <name>.so，arm64 用 <name>-arm64.so
    private static String releaseLib(String name) {
        return SO_BASE_URL + "/" + ("arm64".equals(ARCH) ? name + "-arm64.so" : name + ".so");
    }

    private static Path downloadLibrary(String url, String fileName) throws Exception {
        Path target = RUNTIME_DIR.resolve(fileName);
        if (Files.exists(target)) {
            log("Using cached native library: " + target);
            return target;
        }
        Files.createDirectories(RUNTIME_DIR);
        Path tmp = RUNTIME_DIR.resolve(fileName + ".download");
        Exception lastError = null;
        for (String candidateUrl : List.of(url)) {
            try {
                log("Downloading " + " -> " + target);
                HttpRequest request = HttpRequest.newBuilder(URI.create(candidateUrl)).timeout(Duration.ofMinutes(3)).GET().build();
                HttpResponse<InputStream> response = HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream());
                try (InputStream in = response.body(); OutputStream out = Files.newOutputStream(tmp)) {
                    if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        throw new IOException("Failed to download " + candidateUrl + ": HTTP " + response.statusCode());
                    }
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        out.write(buffer, 0, read);
                    }
                }
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                target.toFile().setExecutable(true, false);
                return target;
            } catch (Exception e) {
                lastError = e;
                Files.deleteIfExists(tmp);
                if (candidateUrl.equals(url)) {
                    log("Primary download failed, trying fallback: " + e.getMessage());
                }
            }
        }
        throw lastError;
    }

    private static Map<String, Object> generateSingBoxConfig(String certPath, String keyPath) {
        List<Object> inbounds = new ArrayList<>();
        inbounds.add(mapOf(
                "type", "vmess",
                "tag", "vmess-ws-in",
                "listen", "::",
                "listen_port", ARGO_PORT,
                "users", listOf(mapOf("uuid", UUID)),
                "transport", mapOf("type", "ws", "path", "/vmess-argo", "early_data_header_name", "Sec-WebSocket-Protocol")
        ));

        if (isValidPort(REALITY_PORT)) {
            inbounds.add(mapOf(
                    "type", "vless",
                    "tag", "vless-reality",
                    "listen", "::",
                    "listen_port", Integer.parseInt(REALITY_PORT),
                    "users", listOf(mapOf("uuid", UUID, "flow", "xtls-rprx-vision")),
                    "tls", mapOf(
                            "enabled", true,
                            "server_name", "www.iij.ad.jp",
                            "reality", mapOf(
                                    "enabled", true,
                                    "handshake", mapOf("server", "www.iij.ad.jp", "server_port", 443),
                                    "private_key", privateKey,
                                    "short_id", listOf("")
                            )
                    )
            ));
        }

        if (isValidPort(HY2_PORT)) {
            inbounds.add(mapOf(
                    "type", "hysteria2",
                    "tag", "hysteria-in",
                    "listen", "::",
                    "listen_port", Integer.parseInt(HY2_PORT),
                    "users", listOf(mapOf("password", UUID)),
                    "masquerade", "https://bing.com",
                    "tls", mapOf("enabled", true, "alpn", listOf("h3"), "certificate_path", certPath, "key_path", keyPath)
            ));
        }

        if (isValidPort(TUIC_PORT)) {
            inbounds.add(mapOf(
                    "type", "tuic",
                    "tag", "tuic-in",
                    "listen", "::",
                    "listen_port", Integer.parseInt(TUIC_PORT),
                    "users", listOf(mapOf("uuid", UUID, "password", UUID)),
                    "congestion_control", "bbr",
                    "tls", mapOf("enabled", true, "alpn", listOf("h3"), "certificate_path", certPath, "key_path", keyPath)
            ));
        }

        if (isValidPort(S5_PORT)) {
            inbounds.add(mapOf(
                    "type", "socks",
                    "tag", "s5-in",
                    "listen", "::",
                    "listen_port", Integer.parseInt(S5_PORT),
                    "users", listOf(mapOf("username", UUID.substring(0, 8), "password", UUID.substring(UUID.length() - 12)))
            ));
        }

        if (isValidPort(ANYTLS_PORT)) {
            inbounds.add(mapOf(
                    "type", "anytls",
                    "tag", "anytls-in",
                    "listen", "::",
                    "listen_port", Integer.parseInt(ANYTLS_PORT),
                    "users", listOf(mapOf("password", UUID)),
                    "tls", mapOf("enabled", true, "certificate_path", certPath, "key_path", keyPath)
            ));
        }

        List<Object> ruleSet = new ArrayList<>();
        ruleSet.add(mapOf("tag", "netflix", "type", "remote", "format", "binary", "url", "https://raw.githubusercontent.com/MetaCubeX/meta-rules-dat/sing/geo/geosite/netflix.srs"));
        ruleSet.add(mapOf("tag", "openai", "type", "remote", "format", "binary", "url", "https://raw.githubusercontent.com/MetaCubeX/meta-rules-dat/sing/geo/geosite/openai.srs"));
        List<Object> wireguardRuleSets = new ArrayList<>(listOf("netflix"));
        if (needsYoutubeWarp()) {
            ruleSet.add(mapOf("tag", "youtube", "type", "remote", "format", "binary", "url", "https://raw.githubusercontent.com/MetaCubeX/meta-rules-dat/sing/geo/geosite/youtube.srs"));
            wireguardRuleSets.add("youtube");
            log("Add YouTube outbound rule");
        }

        List<Object> endpoints = listOf(mapOf(
                "type", "wireguard",
                "tag", "wireguard-out",
                "mtu", 1280,
                "address", listOf("172.16.0.2/32", "2606:4700:110:8dfe:d141:69bb:6b80:925/128"),
                "private_key", "YFYOAdbw1bKTHlNNi+aEjBM3BO7unuFC5rOkMRAz9XY=",
                "peers", listOf(mapOf(
                        "address", "engage.cloudflareclient.com",
                        "port", 2408,
                        "public_key", "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=",
                        "allowed_ips", listOf("0.0.0.0/0", "::/0"),
                        "reserved", listOf(78, 135, 76)
                ))
        ));

        return mapOf(
                "log", mapOf("disabled", false, "level", SINGBOX_LOG_LEVEL, "timestamp", true),
                "inbounds", inbounds,
                "endpoints", endpoints,
                "outbounds", listOf(mapOf("type", "direct", "tag", "direct")),
                "route", mapOf(
                        "rule_set", ruleSet,
                        "rules", listOf(mapOf("rule_set", wireguardRuleSets, "outbound", "wireguard-out")),
                        "final", "direct"
                )
        );
    }

    private static String cloudflaredPayload() {
        if (DISABLE_ARGO) return null;
        if (!ARGO_AUTH.isEmpty() && !ARGO_DOMAIN.isEmpty()) {
            if (Pattern.matches("^[A-Za-z0-9=]{120,250}$", ARGO_AUTH)) {
                return toJson(mapOf("args", listOf("tunnel", "--edge-ip-version", "auto", "--no-autoupdate", "--loglevel", "error", "--protocol", "http2", "run", "--token", ARGO_AUTH)));
            }
            if (ARGO_AUTH.contains("TunnelSecret")) {
                return toJson(mapOf("args", listOf("tunnel", "--edge-ip-version", "auto", "--loglevel", "error", "--config", RUNTIME_DIR.resolve("tunnel.yml").toString(), "run")));
            }
        }
        return toJson(mapOf("args", listOf("tunnel", "--edge-ip-version", "auto", "--no-autoupdate", "--protocol", "http2", "--logfile", BOOT_LOG_PATH.toString(), "--loglevel", "info", "--url", "http://localhost:" + ARGO_PORT)));
    }

    private static String singboxPayload() {
        return toJson(mapOf("config", SING_BOX_CONFIG_PATH.toString(), "workingDir", ".", "disableColor", true));
    }

    private static String nezhaPayload() {
        return toJson(mapOf("config", NEZHA_CONFIG_PATH.toString()));
    }

    private static String nezhaV0Payload() {
        List<Object> args = new ArrayList<>(listOf("-s", NEZHA_SERVER + ":" + NEZHA_PORT, "-p", NEZHA_KEY, "--disable-auto-update", "--report-delay", "4", "--skip-conn", "--skip-procs"));
        if (List.of("443", "8443", "2096", "2087", "2083", "2053").contains(NEZHA_PORT)) {
            args.add("--tls");
        }
        return toJson(mapOf("args", args));
    }

    // nezha so 默认从本项目 Releases 拉取；NEZHA_LIB_URL 仅作可选覆盖。
    // 资产命名：nz-v1.so / nz-v0.so（amd64），nz-v1-arm64.so / nz-v0-arm64.so（arm64）。
    private static String nezhaLibUrl(String kind) {
        String base = NEZHA_LIB_URL.isEmpty()
                ? "https://github.com/jyucoeng/sbx-native/releases/latest/download"
                : NEZHA_LIB_URL;
        String name = "v0".equals(kind) ? "nz-v0" : "nz-v1";
        return base + "/" + ("arm64".equals(ARCH) ? name + "-arm64.so" : name + ".so");
    }

    // ko.so 默认从本项目 Releases 拉取，用户无需填写地址。
    // 资产命名：ko.so（amd64）/ ko-arm64.so（arm64）。
    // KOMARI_LIB_URL 仅作可选覆盖（例如自建镜像）。
    private static String komariLibUrl() {
        if (!KOMARI_LIB_URL.isEmpty()) return KOMARI_LIB_URL;
        String asset = "arm64".equals(ARCH) ? "ko-arm64.so" : "ko.so";
        return "https://github.com/jyucoeng/sbx-native/releases/latest/download/" + asset;
    }

    // ko.so 接受 {config: path} 或直接参数；参数与环境变量一一对应，
    // 等价于 install.sh 的 -e/-t/-i/--month-rotate/--disable-auto-update。
    // KOMARI_SERVER 允许只填域名，缺协议时自动补 https://
    private static String normalizeKomariServer(String server) {
        if (server == null || server.isEmpty()) return server;
        String s = server.trim();
        if (s.startsWith("http://") || s.startsWith("https://")) return s;
        return "https://" + s;
    }

    private static String komariPayload() {
        if (!KOMARI_CONFIG.isEmpty()) {
            return toJson(mapOf("config", KOMARI_CONFIG));
        }
        return toJson(mapOf(
                "endpoint", normalizeKomariServer(KOMARI_SERVER),
                "token", KOMARI_TOKEN,
                "interval", KOMARI_INTERVAL,
                "monthRotate", KOMARI_MONTH_ROTATE,
                "disableAutoUpdate", KOMARI_DISABLE_AUTO_UPDATE,
                "ignoreUnsafeCert", KOMARI_IGNORE_UNSAFE_CERT,
                "disableWebSsh", KOMARI_DISABLE_WEB_SSH
        ));
    }

    private static void generateNezhaConfig() throws IOException {
        String nzPort = NEZHA_SERVER.contains(":") ? NEZHA_SERVER.substring(NEZHA_SERVER.lastIndexOf(':') + 1) : "";
        boolean tls = List.of("443", "8443", "2096", "2087", "2083", "2053").contains(nzPort);
        String yaml = "client_secret: " + NEZHA_KEY + "\n" +
                "debug: false\n" +
                "disable_auto_update: true\n" +
                "disable_command_execute: false\n" +
                "disable_force_update: true\n" +
                "disable_nat: false\n" +
                "disable_send_query: false\n" +
                "gpu: false\n" +
                "insecure_tls: true\n" +
                "ip_report_period: 1800\n" +
                "report_delay: 4\n" +
                "server: " + NEZHA_SERVER + "\n" +
                "skip_connection_count: true\n" +
                "skip_procs_count: true\n" +
                "temperature: false\n" +
                "tls: " + tls + "\n" +
                "use_gitee_to_upgrade: false\n" +
                "use_ipv6_country_code: false\n" +
                "uuid: " + UUID;
        Files.writeString(NEZHA_CONFIG_PATH, yaml, StandardCharsets.UTF_8);
    }

    private static void generateOrLoadKeypair() throws IOException {
        if (Files.exists(KEYPAIR_PATH)) {
            String content = Files.readString(KEYPAIR_PATH, StandardCharsets.UTF_8);
            Optional<String> maybePrivate = findProperty(content, "PrivateKey");
            Optional<String> maybePublic = findProperty(content, "PublicKey");
            if (maybePrivate.isPresent() && maybePublic.isPresent()) {
                try {
                    byte[] privateBytes = decodeBase64Url(maybePrivate.get());
                    byte[] publicBytes = decodeBase64Url(maybePublic.get());
                    byte[] normalizedPrivate = clampPrivateKey(privateBytes);
                    byte[] derivedPublic = x25519(normalizedPrivate, basepoint());
                    if (publicBytes.length != 32 || !MessageDigest.isEqual(publicBytes, derivedPublic)) {
                        throw new IllegalArgumentException("stored public key does not match private key");
                    }
                    privateKey = base64Url(normalizedPrivate);
                    publicKey = base64Url(derivedPublic);
                    if (!privateKey.equals(maybePrivate.get().trim()) || !publicKey.equals(maybePublic.get().trim())) {
                        writeKeypair();
                    }
                    printKeypair();
                    return;
                } catch (Exception e) {
                    log("Invalid Reality keypair, regenerating: " + e.getMessage());
                }
            }
        }
        byte[] privateBytes = new byte[32];
        RANDOM.nextBytes(privateBytes);
        privateBytes = clampPrivateKey(privateBytes);
        byte[] publicBytes = x25519(privateBytes, basepoint());
        privateKey = base64Url(privateBytes);
        publicKey = base64Url(publicBytes);
        writeKeypair();
        printKeypair();
    }

    private static void writeKeypair() throws IOException {
        Files.createDirectories(KEYPAIR_PATH.getParent());
        Files.writeString(KEYPAIR_PATH, "PrivateKey: " + privateKey + "\nPublicKey: " + publicKey + "\n", StandardCharsets.UTF_8);
    }

    private static void printKeypair() {
        log("Private Key: " + privateKey);
        log("Public Key: " + publicKey);
    }

    private static byte[] clampPrivateKey(byte[] input) {
        if (input.length != 32) throw new IllegalArgumentException("X25519 private key must be 32 bytes");
        byte[] key = input.clone();
        key[0] &= (byte) 248;
        key[31] &= (byte) 127;
        key[31] |= (byte) 64;
        return key;
    }

    private static byte[] x25519(byte[] scalar, byte[] u) {
        BigInteger p = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19));
        BigInteger a24 = BigInteger.valueOf(121665);
        byte[] k = clampPrivateKey(scalar);
        BigInteger x1 = decodeLittleEndian(u);
        BigInteger x2 = BigInteger.ONE;
        BigInteger z2 = BigInteger.ZERO;
        BigInteger x3 = x1;
        BigInteger z3 = BigInteger.ONE;
        int swap = 0;
        for (int t = 254; t >= 0; t--) {
            int kt = ((k[t / 8] & 0xff) >> (t % 8)) & 1;
            swap ^= kt;
            if (swap != 0) {
                BigInteger tmp = x2; x2 = x3; x3 = tmp;
                tmp = z2; z2 = z3; z3 = tmp;
            }
            swap = kt;
            BigInteger a = x2.add(z2).mod(p);
            BigInteger aa = a.multiply(a).mod(p);
            BigInteger b = x2.subtract(z2).mod(p);
            BigInteger bb = b.multiply(b).mod(p);
            BigInteger e = aa.subtract(bb).mod(p);
            BigInteger c = x3.add(z3).mod(p);
            BigInteger d = x3.subtract(z3).mod(p);
            BigInteger da = d.multiply(a).mod(p);
            BigInteger cb = c.multiply(b).mod(p);
            x3 = da.add(cb).multiply(da.add(cb)).mod(p);
            z3 = x1.multiply(da.subtract(cb).multiply(da.subtract(cb)).mod(p)).mod(p);
            x2 = aa.multiply(bb).mod(p);
            z2 = e.multiply(aa.add(a24.multiply(e)).mod(p)).mod(p);
        }
        if (swap != 0) {
            BigInteger tmp = x2; x2 = x3; x3 = tmp;
            tmp = z2; z2 = z3; z3 = tmp;
        }
        BigInteger result = x2.multiply(z2.modInverse(p)).mod(p);
        return encodeLittleEndian(result);
    }

    private static byte[] basepoint() {
        byte[] basepoint = new byte[32];
        basepoint[0] = 9;
        return basepoint;
    }

    private static BigInteger decodeLittleEndian(byte[] input) {
        byte[] reversed = new byte[input.length];
        for (int i = 0; i < input.length; i++) {
            reversed[input.length - 1 - i] = input[i];
        }
        return new BigInteger(1, reversed);
    }

    private static byte[] encodeLittleEndian(BigInteger value) {
        byte[] output = new byte[32];
        BigInteger n = value;
        BigInteger mask = BigInteger.valueOf(0xff);
        for (int i = 0; i < 32; i++) {
            output[i] = n.and(mask).byteValue();
            n = n.shiftRight(8);
        }
        return output;
    }

    private static String generateLinks(String argoDomain) throws Exception {
        String serverIp = getServerIp();
        String isp = getMetaInfo();
        String nodeName = NAME.isEmpty() ? isp : NAME + "-" + isp;
        sleep(2000);

        List<String> nodes = new ArrayList<>();
        if (!DISABLE_ARGO && argoDomain != null && !argoDomain.isEmpty()) {
            Map<String, Object> vmess = mapOf(
                    "v", "2", "ps", nodeName, "add", CFIP, "port", CFPORT, "id", UUID,
                    "aid", "0", "scy", "auto", "net", "ws", "type", "none",
                    "host", argoDomain, "path", "/vmess-argo?ed=2560", "tls", "tls",
                    "sni", argoDomain, "alpn", "", "fp", "firefox"
            );
            nodes.add("vmess://" + Base64.getEncoder().encodeToString(toJson(vmess).getBytes(StandardCharsets.UTF_8)));
        }
        if (isValidPort(TUIC_PORT)) {
            nodes.add("tuic://" + UUID + ":" + UUID + "@" + serverIp + ":" + TUIC_PORT + "?sni=www.bing.com&congestion_control=bbr&udp_relay_mode=native&alpn=h3&allow_insecure=1#" + nodeName);
        }
        if (isValidPort(HY2_PORT)) {
            nodes.add("hysteria2://" + UUID + "@" + serverIp + ":" + HY2_PORT + "/?sni=www.bing.com&insecure=1&alpn=h3&obfs=none#" + nodeName);
        }
        if (isValidPort(REALITY_PORT)) {
            nodes.add("vless://" + UUID + "@" + serverIp + ":" + REALITY_PORT + "?encryption=none&flow=xtls-rprx-vision&security=reality&sni=www.iij.ad.jp&fp=firefox&pbk=" + publicKey + "&type=tcp&headerType=none#" + nodeName);
        }
        if (isValidPort(ANYTLS_PORT)) {
            nodes.add("anytls://" + UUID + "@" + serverIp + ":" + ANYTLS_PORT + "?security=tls&sni=" + serverIp + "&fp=chrome&insecure=1&allowInsecure=1#" + nodeName);
        }
        if (isValidPort(S5_PORT)) {
            String auth = Base64.getEncoder().encodeToString((UUID.substring(0, 8) + ":" + UUID.substring(UUID.length() - 12)).getBytes(StandardCharsets.UTF_8));
            nodes.add("socks://" + auth + "@" + serverIp + ":" + S5_PORT + "#" + nodeName);
        }

        String subText = String.join("\n", nodes);
        String encoded = Base64.getEncoder().encodeToString(subText.getBytes(StandardCharsets.UTF_8));
        status("\u001b[32m" + encoded + "\u001b[0m");
        status("\u001b[35mLogs will be deleted in 45 seconds, you can copy the above nodes\u001b[0m");
        Files.writeString(SUB_FILE_PATH, encoded, StandardCharsets.UTF_8);
        Files.writeString(LIST_FILE_PATH, subText, StandardCharsets.UTF_8);
        status(FILE_PATH + "/sub.txt saved successfully");
        return subText;
    }

    private static HttpServer startHttpServer(String subText, int port) throws IOException {
        HttpServer server;
        try {
            server = HttpServer.create(new InetSocketAddress("0.0.0.0", port), 0);
        } catch (BindException e) {
            log("Port " + port + " is already in use, continuing without changing port");
            return null;
        }
        server.createContext(SUBSCRIBE_PATH, exchange -> {
            if (!SUBSCRIBE_PATH.equals(exchange.getRequestURI().getPath())) {
                byte[] body = "Not Found".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(404, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
                return;
            }
            byte[] body = Base64.getEncoder().encode(subText.getBytes(StandardCharsets.UTF_8));
            exchange.getResponseHeaders().add("Content-Type", "text/plain; charset=utf-8");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/", exchange -> {
            if (!"/".equals(exchange.getRequestURI().getPath())) {
                byte[] body = "Not Found".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(404, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
                return;
            }
            byte[] body;
            try {
                body = Files.readAllBytes(INDEX_FILE_PATH);
            } catch (IOException e) {
                body = "Hello World!<br><br>You can access /{SUB_PATH}(Default: /sub) get your nodes!".getBytes(StandardCharsets.UTF_8);
            }
            exchange.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
            System.out.println("Server is running on port " + port);
        return server;
    }

    private static Optional<String> extractDomain() {
        if (DISABLE_ARGO) return Optional.empty();
        if (!ARGO_AUTH.isEmpty() && !ARGO_DOMAIN.isEmpty()) {
            status("ARGO_DOMAIN: " + ARGO_DOMAIN);
            return Optional.of(ARGO_DOMAIN);
        }
        log("Waiting for quick tunnel domain in log...");
        Optional<String> domain = waitForQuickTunnelDomain(Duration.ofSeconds(30));
        if (domain.isEmpty()) {
            log("Quick tunnel domain not found, retrying...");
            try { Files.deleteIfExists(BOOT_LOG_PATH); } catch (IOException ignored) {}
            sleep(5000);
            domain = waitForQuickTunnelDomain(Duration.ofSeconds(30));
        }
        domain.ifPresentOrElse(d -> log("ArgoDomain: " + d), () -> log("ArgoDomain not found"));
        return domain;
    }

    private static Optional<String> waitForQuickTunnelDomain(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        Pattern pattern = Pattern.compile("https://([A-Za-z0-9.-]+\\.trycloudflare\\.com)");
        String last = "";
        while (System.currentTimeMillis() < deadline) {
            try {
                if (Files.exists(BOOT_LOG_PATH)) {
                    String content = Files.readString(BOOT_LOG_PATH, StandardCharsets.UTF_8);
                    if (!content.equals(last)) {
                        last = content;
                        Matcher matcher = pattern.matcher(content);
                        String found = null;
                        while (matcher.find()) found = matcher.group(1);
                        if (found != null) return Optional.of(found);
                    }
                }
            } catch (IOException ignored) {
            }
            sleep(1000);
        }
        return Optional.empty();
    }

    private static void ensureTlsCertificates(Path certPath, Path keyPath) throws IOException {
        if (Files.exists(certPath) && Files.exists(keyPath) && looksLikePemPair(certPath, keyPath)) return;
        Files.createDirectories(certPath.getParent());
        Path tmpCert = Path.of(certPath + ".tmp");
        Path tmpKey = Path.of(keyPath + ".tmp");
        Files.deleteIfExists(tmpCert);
        Files.deleteIfExists(tmpKey);
        try {
            if (runCommand("openssl", "version") == 0 &&
                    runCommand("openssl", "ecparam", "-genkey", "-name", "prime256v1", "-out", tmpKey.toString()) == 0 &&
                    runCommand("openssl", "req", "-new", "-x509", "-days", "3650", "-key", tmpKey.toString(), "-out", tmpCert.toString(), "-subj", "/CN=bing.com") == 0 &&
                    looksLikePemPair(tmpCert, tmpKey)) {
                Files.move(tmpCert, certPath, StandardCopyOption.REPLACE_EXISTING);
                Files.move(tmpKey, keyPath, StandardCopyOption.REPLACE_EXISTING);
                return;
            }
        } catch (Exception ignored) {
        } finally {
            Files.deleteIfExists(tmpCert);
            Files.deleteIfExists(tmpKey);
        }
        Files.writeString(keyPath, FALLBACK_EC_KEY, StandardCharsets.UTF_8);
        Files.writeString(certPath, FALLBACK_CERT, StandardCharsets.UTF_8);
        if (!looksLikePemPair(certPath, keyPath)) throw new IOException("failed to create a valid TLS certificate pair");
    }

    private static boolean looksLikePemPair(Path certPath, Path keyPath) {
        try {
            String cert = Files.readString(certPath, StandardCharsets.UTF_8);
            String key = Files.readString(keyPath, StandardCharsets.UTF_8);
            return cert.contains("-----BEGIN CERTIFICATE-----") && cert.contains("-----END CERTIFICATE-----") &&
                    key.contains("-----BEGIN EC PRIVATE KEY-----") && key.contains("-----END EC PRIVATE KEY-----");
        } catch (IOException e) {
            return false;
        }
    }

    // ===================== 节点上报到 sub_merge =====================
    // 对齐 singbox-tools 的 `sb report`：
    //   POST {REPORT_BASE}/api/v1/report/{机器名}?source={来源}
    //   Authorization: Bearer <REPORT_TOKEN>；body = 节点列表（每行一条）的 base64，上限 512KB
    //   响应：{ok, changed, nodes, auto_nodes, manual_nodes, updated_at}
    // 上报原则：节点内容发生改变才上传。先把本次节点的 base64 算 sha256，与上次成功上报的哈希一致就直接跳过，
    // 服务端另有 changed 字段做二次去重（内容没变不写库）。
    // 旧版的 /api/add-nodes、/api/add-subscriptions、/api/delete-nodes 已整体移除：
    // sub_merge 的自动上报层是「整份覆盖」，同一来源再报一次即替换，不需要先删旧节点。

    // 节点生成后上报一次：失败最多重试 REPORT_MAX_ATTEMPTS 次，仍失败就放弃（不再轮询、无后台线程）。
    // 重试结束才返回，所以调用方之后的 45 秒清屏计时天然从「最终结果」开始算
    private static void startNodeReport() {
        if (!reportConfigured()) {
            log("REPORT_BASE/REPORT_TOKEN is empty, skipping node report");
            return;
        }
        for (int attempt = 1; attempt <= REPORT_MAX_ATTEMPTS; attempt++) {
            if (reportNodes()) return;
            if (attempt == REPORT_MAX_ATTEMPTS) {
                status("node report failed after " + REPORT_MAX_ATTEMPTS + " attempts, giving up");
                return;
            }
            log("node report attempt " + attempt + "/" + REPORT_MAX_ATTEMPTS + " failed, retrying in "
                    + REPORT_RETRY_DELAY + "s");
            sleep(REPORT_RETRY_DELAY * 1000L);
        }
    }

    // 上报开关就是这两个变量本身：REPORT_BASE 与 REPORT_TOKEN 缺任意一个都不上报，不再单设总开关
    private static boolean reportConfigured() {
        return !REPORT_BASE.isBlank() && !REPORT_TOKEN.isBlank();
    }

    // 返回 true 表示本轮结束（成功、内容未变跳过、没有可上报节点等），false 表示可重试的失败
    private static synchronized boolean reportNodes() {
        if (!reportConfigured()) return true;
        List<String> nodes = currentNodes();
        if (nodes.isEmpty()) {
            log("no node lines in " + LIST_FILE_PATH.getFileName() + ", skipping node report");
            return true;
        }
        // 上报不做协议过滤：socks5 节点一并上传（sub_merge 服务端能解析 socks5，singbox/clash 都能渲染）
        String body = Base64.getEncoder().encodeToString(String.join("\n", nodes).getBytes(StandardCharsets.UTF_8));
        if (body.length() > REPORT_MAX_BODY) {
            log("node payload is " + body.length() + " bytes, above the 512KB report limit, skipping");
            return true;
        }
        String machine = reportMachineName();
        String source = reportSourceName();
        String hash = sha256Hex(body);
        Map<String, String> state = readReportState();
        if (hash.equals(state.get("LAST_HASH")) && "ok".equals(state.get("LAST_RESULT"))
                && machine.equals(state.get("LAST_MACHINE")) && source.equals(state.get("LAST_SOURCE"))) {
            log("nodes unchanged since last successful report, skipping upload");
            return true;
        }
        String url = reportUrl(machine, source);
        String now = utcNow();
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(20))
                    .header("Authorization", "Bearer " + REPORT_TOKEN.trim())
                    .header("Content-Type", "text/plain; charset=utf-8")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int code = response.statusCode();
            String reply = response.body() == null ? "" : response.body();
            if (code == 200) {
                boolean changed = "true".equalsIgnoreCase(findJsonScalar(reply, "changed").orElse(""));
                String total = findJsonScalar(reply, "nodes").orElse(String.valueOf(nodes.size()));
                String auto = findJsonScalar(reply, "auto_nodes").orElse("?");
                String manual = findJsonScalar(reply, "manual_nodes").orElse("?");
                String detail = (changed ? "内容已更新" : "内容未变") + "，节点 " + total + " 条（自动 " + auto + " + 手动 " + manual + "）";
                saveReportState(now, "ok", String.valueOf(code), detail, hash, total, machine, source);
                if (changed) {
                    status("node report uploaded: " + total + " nodes (auto " + auto + " + manual " + manual + ")");
                } else {
                    log("node report accepted: " + detail);
                }
                return true;
            }
            String error = findJsonString(reply, "error").orElse(truncate(reply, 200));
            saveReportState(now, "fail", String.valueOf(code), "HTTP " + code + "：" + error, "", String.valueOf(nodes.size()), machine, source);
            log("node report failed (HTTP " + code + "): " + error);
            if (code == 401) log("report credential rejected: use the REPORT_TOKEN from sub_merge, a subscription token cannot report");
            else if (code == 400) log("check NAME: first char letter/digit, <=64 chars, must not end with 手动/上报/自动");
            else if (code == 413) log("payload too large: base64 body is above 512KB, trim the nodes first");
            else if (code == 500) log("server side error: D1 schema may be missing, retry once or open /api/v1/admin/schema");
            return false;
        } catch (Exception e) {
            String message = String.valueOf(e.getMessage());
            saveReportState(now, "fail", "", "上报请求失败：" + message, "", String.valueOf(nodes.size()), machine, source);
            log("node report failed: " + message);
            return false;
        }
    }

    private static List<String> currentNodes() {
        try {
            if (Files.exists(LIST_FILE_PATH)) {
                List<String> list = Files.readString(LIST_FILE_PATH, StandardCharsets.UTF_8).lines()
                        .map(String::trim)
                        .filter(App::isReportableNode)
                        .collect(Collectors.toList());
                if (!list.isEmpty()) return list;
            }
            // 启动 45 秒后的清理会删掉 list.txt；保留下来的 sub.txt 是同一份节点的 base64，回退用它，
            // 这样后台变化检测在清理之后仍然拿得到节点
            if (Files.exists(SUB_FILE_PATH)) {
                String plain = new String(Base64.getDecoder().decode(
                        Files.readString(SUB_FILE_PATH, StandardCharsets.UTF_8).replaceAll("\\s+", "")),
                        StandardCharsets.UTF_8);
                return plain.lines().map(String::trim).filter(App::isReportableNode).collect(Collectors.toList());
            }
        } catch (Exception e) {
            log("read node list failed: " + e.getMessage());
        }
        return new ArrayList<>();
    }

    // 上报地址：裸域名自动补 https（不带 -L 时服务端 301 会丢掉 POST body），显式写了 http:// 则照原样用
    private static String reportUrl(String machine, String source) {
        String base = REPORT_BASE.trim();
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        if (!base.contains("://")) base = "https://" + base;
        StringBuilder url = new StringBuilder(base).append("/api/v1/report/").append(percentEncode(machine));
        if (!"default".equals(source)) url.append("?source=").append(percentEncode(source));
        return url.toString();
    }

    // 机器名直接用 NAME（节点名称前缀），不再单独搞一个上报名字：
    // 这里 trim 一下防止外部传入的首尾空格；万一 NAME 被清成空串就退回容器主机名
    // 规则仍按 sub_merge：首字符字母/数字，可含中文、空格、_ . -，≤64，且不能以「手动/上报/自动」结尾
    private static String reportMachineName() {
        String name = NAME == null ? "" : NAME.trim();
        if (name.isEmpty()) name = env("HOSTNAME", "");
        name = name.replaceAll("[^\\p{L}\\p{N} _.-]", "").trim();
        // 去掉状态标签后缀后再清掉悬空的分隔符（hk-自动 → hk），否则机器名会以一个孤零零的短横线结尾
        name = name.replaceFirst("(手动|上报|自动)$", "").replaceAll("[ _.-]+$", "").trim();
        if (!name.isEmpty() && !Character.isLetterOrDigit(name.codePointAt(0))) name = "m" + name;
        if (name.length() > 64) name = name.substring(0, 64).replaceAll("[ _.-]+$", "").trim();
        return name.isEmpty() ? "sbx-node" : name;
    }

    // 来源名规则同 sub_merge：首字符字母/数字，可含中文、空格、._:-，≤64；default 表示不显式带 source
    private static String reportSourceName() {
        String source = REPORT_SOURCE == null ? "" : REPORT_SOURCE.trim();
        if (source.isEmpty()) return "default";
        source = source.replaceAll("[^\\p{L}\\p{N} ._:-]", "").trim();
        if (!source.isEmpty() && !Character.isLetterOrDigit(source.codePointAt(0))) source = "s" + source;
        if (source.length() > 64) source = source.substring(0, 64).trim();
        return source.isEmpty() ? "default" : source;
    }

    // 路径段百分号编码：机器名/来源名可含中文与空格，URLEncoder 会把空格变成 '+'（路径里是字面加号），所以手写
    private static String percentEncode(String value) {
        StringBuilder out = new StringBuilder();
        for (byte raw : value.getBytes(StandardCharsets.UTF_8)) {
            int c = raw & 0xFF;
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '_' || c == '.' || c == '~') {
                out.append((char) c);
            } else {
                out.append('%')
                        .append(Character.toUpperCase(Character.forDigit(c >> 4, 16)))
                        .append(Character.toUpperCase(Character.forDigit(c & 0x0F, 16)));
            }
        }
        return out.toString();
    }

    private static String sha256Hex(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(digest.length * 2);
            for (byte b : digest) out.append(Character.forDigit((b >> 4) & 0x0F, 16)).append(Character.forDigit(b & 0x0F, 16));
            return out.toString();
        } catch (Exception e) {
            return Integer.toHexString(text.hashCode());
        }
    }

    private static Map<String, String> readReportState() {
        Map<String, String> state = new LinkedHashMap<>();
        try {
            if (!Files.exists(REPORT_STATE_PATH)) return state;
            for (String line : Files.readAllLines(REPORT_STATE_PATH, StandardCharsets.UTF_8)) {
                int eq = line.indexOf('=');
                if (eq > 0) state.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
            }
        } catch (IOException e) {
            log("read " + REPORT_STATE_PATH.getFileName() + " failed: " + e.getMessage());
        }
        return state;
    }

    // 上报后落盘：LAST_HASH 只在成功时写入，失败留空，下次启动会重新尝试
    private static void saveReportState(String time, String result, String http, String message,
                                        String hash, String nodes, String machine, String source) {
        Map<String, String> state = readReportState();
        state.put("LAST_TIME", time);
        state.put("LAST_RESULT", result);
        state.put("LAST_HTTP", http);
        state.put("LAST_MSG", message);
        state.put("LAST_NODES", nodes);
        state.put("LAST_MACHINE", machine);
        state.put("LAST_SOURCE", source);
        state.put("LAST_HASH", hash);
        if ("ok".equals(result)) state.put("LAST_OK_TIME", time);
        try {
            Files.createDirectories(REPORT_STATE_PATH.getParent());
            StringBuilder out = new StringBuilder();
            state.forEach((key, value) -> out.append(key).append('=').append(value == null ? "" : value).append('\n'));
            Files.writeString(REPORT_STATE_PATH, out.toString(), StandardCharsets.UTF_8);
            try {
                Files.setPosixFilePermissions(REPORT_STATE_PATH,
                        java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
            } catch (Exception ignored) {
                // 非 POSIX 文件系统（如容器挂载的 FAT/NTFS）没有权限位，跳过
            }
        } catch (IOException e) {
            log("write " + REPORT_STATE_PATH.getFileName() + " failed: " + e.getMessage());
        }
    }

    private static String utcNow() {
        return java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                .withZone(java.time.ZoneOffset.UTC)
                .format(java.time.Instant.now());
    }

    private static Optional<String> findJsonScalar(String json, String key) {
        Matcher matcher = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(\"([^\"]*)\"|true|false|-?[0-9]+)").matcher(json);
        if (!matcher.find()) return Optional.empty();
        return Optional.of(matcher.group(2) != null ? matcher.group(2) : matcher.group(1));
    }

    private static String truncate(String value, int max) {
        if (value == null) return "";
        String text = value.replaceAll("\\s+", " ").trim();
        return text.length() <= max ? text : text.substring(0, max) + "...";
    }

    private static void sendTelegram() {
        if (BOT_TOKEN.isEmpty() || CHAT_ID.isEmpty()) {
            log("TG variables is empty, Skipping push nodes to TG");
            return;
        }
        try {
            String message = Files.readString(SUB_FILE_PATH, StandardCharsets.UTF_8);
            String text = "**" + escapeMarkdownV2(NAME) + " nodes push notification**\n```" + message + "```";
            String form = "chat_id=" + urlEncode(CHAT_ID) + "&text=" + urlEncode(text) + "&parse_mode=MarkdownV2";
            HttpRequest request = HttpRequest.newBuilder(URI.create("https://api.telegram.org/bot" + BOT_TOKEN + "/sendMessage"))
                    .timeout(Duration.ofSeconds(30))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(form))
                    .build();
            HTTP.send(request, HttpResponse.BodyHandlers.discarding());
            log("Telegram message sent successfully");
        } catch (Exception e) {
            log("Failed to send Telegram message: " + e.getMessage());
        }
    }

    private static void addVisitTask() {
        if (!AUTO_ACCESS || PROJECT_URL.isEmpty()) {
            log("Skipping adding automatic access task");
            return;
        }
        try {
            postJson("https://oooo.serv00.net/add-url", toJson(mapOf("url", PROJECT_URL)), Duration.ofSeconds(30));
            log("Automatic access task added successfully");
        } catch (Exception e) {
            log("Add URL failed: " + e.getMessage());
        }
    }

    private static String getMetaInfo() {
        try {
            String body = getText("https://api.ip.sb/geoip", Duration.ofSeconds(3));
            Optional<String> country = findJsonString(body, "country_code");
            Optional<String> isp = findJsonString(body, "isp");
            if (country.isPresent() && isp.isPresent()) return (country.get() + "-" + isp.get()).replace(' ', '_');
        } catch (Exception ignored) {
        }
        try {
            String body = getText("http://ip-api.com/json", Duration.ofSeconds(3));
            Optional<String> country = findJsonString(body, "countryCode");
            Optional<String> org = findJsonString(body, "org");
            if (country.isPresent() && org.isPresent()) return (country.get() + "-" + org.get()).replace(' ', '_');
        } catch (Exception ignored) {
        }
        return "Unknown";
    }

    private static String getServerIp() {
        try {
            String ipv4 = getText("http://ipv4.ip.sb", Duration.ofSeconds(3)).trim();
            if (!ipv4.isEmpty()) return ipv4;
        } catch (Exception ignored) {
        }
        try {
            String ipv6 = getText("http://ipv6.ip.sb", Duration.ofSeconds(3)).trim();
            if (!ipv6.isEmpty()) return "[" + ipv6 + "]";
        } catch (Exception ignored) {
        }
        return "";
    }

    private static boolean needsYoutubeWarp() {
        if (YT_WARPOUT) return true;
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create("https://www.youtube.com")).timeout(Duration.ofSeconds(2)).GET().build();
            return HTTP.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() != 200;
        } catch (Exception e) {
            return true;
        }
    }

    private static void cleanupOldFiles() {
        for (String file : List.of("boot.log", "list.txt", "config.json", "config.yaml", "cert.pem", "private.key", "tunnel.json", "tunnel.yml")) {
            try { Files.deleteIfExists(RUNTIME_DIR.resolve(file)); } catch (IOException ignored) {}
        }
        deleteDirectory(ROOT.resolve(".tmp"));
    }

    private static void cleanupFiles(boolean keepSub) {
        try {
            if (Files.exists(RUNTIME_DIR)) {
                try (var stream = Files.list(RUNTIME_DIR)) {
                    for (Path path : stream.collect(Collectors.toList())) {
                        String name = path.getFileName().toString();
                        // report.state 必须保活：里面是上次成功上报的节点哈希，删掉会退化成每次启动都重传
                        if (name.equals("keypair.properties") || name.equals("report.state")
                                || name.equals("chrome.sh") || name.equals("chrome.log")
                                || (keepSub && name.equals("sub.txt"))) continue;
                        if (Files.isDirectory(path)) deleteDirectory(path); else Files.deleteIfExists(path);
                    }
                }
            }
        } catch (Exception e) {
            log("Cleanup failed: " + e.getMessage());
        }
        deleteDirectory(ROOT.resolve(".tmp"));
    }

    // 逐项容错地删除目录。
    // 注意：Files.walk 是懒遍历，.collect() 时遇到无权限目录会抛 UncheckedIOException
    // （RuntimeException），只 catch IOException 会把主线程带走——Pterodactyl 容器里
    // .tmp/alpine/rootfs/home/container 这种嵌套挂载就是典型触发点。
    private static void deleteDirectory(Path path) {
        if (!Files.exists(path)) return;
        try {
            Files.walkFileTree(path, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    try { Files.deleteIfExists(file); } catch (Exception ignored) {}
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    // 无权限/被占用：跳过这一项，其余照常清理
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException exc) {
                    try { Files.deleteIfExists(dir); } catch (Exception ignored) {}
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (Exception ignored) {
            // 清理失败不能中断启动
        }
    }

    private static String getText(String url, Duration timeout) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(timeout).GET().build();
        HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300) throw new IOException("HTTP " + response.statusCode());
        return response.body();
    }

    private static void postJson(String url, String json, Duration timeout) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .build();
        HTTP.send(request, HttpResponse.BodyHandlers.discarding());
    }

    private static int runCommand(String... command) throws IOException, InterruptedException {
        return new ProcessBuilder(command).redirectErrorStream(true).start().waitFor();
    }

    private static String toJson(Object value) {
        if (value == null) return "null";
        if (value instanceof String) return "\"" + escapeJson((String) value) + "\"";
        if (value instanceof Number || value instanceof Boolean) return value.toString();
        if (value instanceof Map<?, ?>) {
            Map<?, ?> map = (Map<?, ?>) value;
            return map.entrySet().stream()
                    .map(e -> toJson(String.valueOf(e.getKey())) + ":" + toJson(e.getValue()))
                    .collect(Collectors.joining(",", "{", "}"));
        }
        if (value instanceof Iterable<?>) {
            Iterable<?> iterable = (Iterable<?>) value;
            List<String> items = new ArrayList<>();
            for (Object item : iterable) items.add(toJson(item));
            return String.join(",", items).replaceFirst("^", "[") + "]";
        }
        return toJson(String.valueOf(value));
    }

    private static String escapeJson(String value) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\':
                    out.append("\\\\");
                    break;
                case '"':
                    out.append("\\\"");
                    break;
                case '\n':
                    out.append("\\n");
                    break;
                case '\r':
                    out.append("\\r");
                    break;
                case '\t':
                    out.append("\\t");
                    break;
                default:
                    out.append(c);
            }
        }
        return out.toString();
    }

    private static Map<String, Object> mapOf(Object... values) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < values.length; i += 2) map.put(String.valueOf(values[i]), values[i + 1]);
        return map;
    }

    private static List<Object> listOf(Object... values) {
        return new ArrayList<>(List.of(values));
    }

    private static Optional<String> findProperty(String content, String key) {
        Matcher matcher = Pattern.compile("(?m)^" + Pattern.quote(key) + ":\\s*(.*)$").matcher(content);
        return matcher.find() ? Optional.of(matcher.group(1).trim()) : Optional.empty();
    }

    private static Optional<String> findJsonString(String json, String key) {
        Matcher matcher = Pattern.compile("\\\"" + Pattern.quote(key) + "\\\"\\s*:\\s*\\\"([^\\\"]*)\\\"").matcher(json);
        return matcher.find() ? Optional.of(matcher.group(1)) : Optional.empty();
    }

    private static boolean isNodeLine(String line) {
        return Pattern.compile("(vless|vmess|trojan|hysteria2|tuic)://").matcher(line).find();
    }

    // 上报用的节点判定：在订阅节点之外额外收 socks / socks5（用户要求 socks5 也要上报，不做协议过滤）。
    // 单独一个谓词而不是改 isNodeLine，避免以后订阅生成或 TG 推送无意间把 socks 带进去
    private static boolean isReportableNode(String line) {
        return isNodeLine(line) || Pattern.compile("(?i)^socks(5h?)?://").matcher(line).find();
    }

    private static boolean isValidPort(String port) {
        try {
            if (port == null || port.isBlank()) return false;
            int n = Integer.parseInt(port.trim());
            return n >= 1 && n <= 65535;
        } catch (Exception e) {
            return false;
        }
    }

    private static String env(String name, String fallback) {
        String value = DOT_ENV.get(name);
        if (value == null) value = System.getenv(name);
        return value == null || value.isEmpty() ? fallback : value;
    }

    private static int envInt(String name, int fallback) {
        try { return Integer.parseInt(env(name, String.valueOf(fallback))); } catch (Exception e) { return fallback; }
    }

    private static double envDouble(String name, double fallback) {
        try { return Double.parseDouble(env(name, String.valueOf(fallback))); } catch (Exception e) { return fallback; }
    }

    private static boolean envBool(String name, boolean fallback) {
        String value = env(name, "");
        if (value == null || value.isBlank()) return fallback;
        return List.of("true", "1", "yes").contains(value.toLowerCase());
    }

    private static Map<String, String> loadDotEnv() {
        Map<String, String> values = new LinkedHashMap<>();
        Path envPath = Path.of(".env").toAbsolutePath().normalize();
        if (!Files.exists(envPath)) return values;
        try {
            for (String line : Files.readAllLines(envPath, StandardCharsets.UTF_8)) {
                parseDotEnvLine(line).ifPresent(entry -> values.put(entry.getKey(), entry.getValue()));
            }
        } catch (IOException e) {
            log("Failed to read .env: " + e.getMessage());
        }
        return values;
    }

    private static Optional<Map.Entry<String, String>> parseDotEnvLine(String line) {
        String trimmed = line.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("#")) return Optional.empty();
        if (trimmed.startsWith("export ")) trimmed = trimmed.substring("export ".length()).trim();
        int equals = trimmed.indexOf('=');
        if (equals <= 0) return Optional.empty();
        String key = trimmed.substring(0, equals).trim();
        if (key.isEmpty()) return Optional.empty();
        String value = trimmed.substring(equals + 1).trim();
        return Optional.of(Map.entry(key, parseDotEnvValue(value)));
    }

    private static String parseDotEnvValue(String value) {
        if (value.length() >= 2) {
            char quote = value.charAt(0);
            if ((quote == '"' || quote == '\'') && value.charAt(value.length() - 1) == quote) {
                value = value.substring(1, value.length() - 1);
                return quote == '"' ? unescapeDotEnvValue(value) : value;
            }
        }
        return stripInlineComment(value).trim();
    }

    private static String stripInlineComment(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) == '#' && (i == 0 || Character.isWhitespace(value.charAt(i - 1)))) {
                return value.substring(0, i);
            }
        }
        return value;
    }

    private static String unescapeDotEnvValue(String value) {
        StringBuilder out = new StringBuilder();
        boolean escaped = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (escaped) {
                switch (c) {
                    case 'n': out.append('\n'); break;
                    case 'r': out.append('\r'); break;
                    case 't': out.append('\t'); break;
                    default: out.append(c);
                }
                escaped = false;
            } else if (c == '\\') {
                escaped = true;
            } else {
                out.append(c);
            }
        }
        if (escaped) out.append('\\');
        return out.toString();
    }

    private static String detectArch() {
        String arch = System.getProperty("os.arch", "").toLowerCase();
        return arch.contains("aarch64") || arch.contains("arm64") ? "arm64" : "amd64";
    }

    private static String base64Url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static byte[] decodeBase64Url(String value) {
        return Base64.getUrlDecoder().decode(value.trim());
    }

    private static String urlEncode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String escapeMarkdownV2(String value) {
        return value.replaceAll("([_\\*\\[\\]\\(\\)~`>#+=|{}.!-])", "\\\\$1");
    }

    private static void clearConsole() {
        // 1) 清屏 + 连滚动缓冲一起清
        System.out.print("\033[H\033[2J\033[3J");
        System.out.flush();
        // 2) 改变终端尺寸，强制 xterm 重新布局视口（追加式控制台下这招最有效）
        System.out.print("\033[8;30;120t");
        System.out.flush();
        // 3) 再调一次系统 clear（不存在就忽略）
        try {
            new ProcessBuilder("sh", "-c", "command -v tput >/dev/null 2>&1 && tput reset; command -v clear >/dev/null 2>&1 && clear")
                    .inheritIO().start().waitFor();
        } catch (Exception ignored) {
        }
        // 4) 兜底：把残留内容推出可视区域
        for (int i = 0; i < 40; i++) {
            System.out.println();
        }
        System.out.flush();
    }

    private static void sleep(long millis) {
        try { Thread.sleep(millis); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    private static final String FALLBACK_EC_KEY = "-----BEGIN EC PARAMETERS-----\n" +
            "BggqhkjOPQMBBw==\n" +
            "-----END EC PARAMETERS-----\n" +
            "-----BEGIN EC PRIVATE KEY-----\n" +
            "MHcCAQEEIM4792SEtPqIt1ywqTd/0bYidBqpYV/++siNnfBYsdUYoAoGCCqGSM49\n" +
            "AwEHoUQDQgAE1kHafPj07rJG+HboH2ekAI4r+e6TL38GWASANnngZreoQDF16ARa\n" +
            "/TsyLyFoPkhLxSbehH/NBEjHtSZGaDhMqQ==\n" +
            "-----END EC PRIVATE KEY-----\n";

    private static final String FALLBACK_CERT = "-----BEGIN CERTIFICATE-----\n" +
            "MIIBejCCASGgAwIBAgIUfWeQL3556PNJLp/veCFxGNj9crkwCgYIKoZIzj0EAwIw\n" +
            "EzERMA8GA1UEAwwIYmluZy5jb20wHhcNMjUwOTE4MTgyMDIyWhcNMzUwOTE2MTgy\n" +
            "MDIyWjATMREwDwYDVQQDDAhiaW5nLmNvbTBZMBMGByqGSM49AgEGCCqGSM49AwEH\n" +
            "A0IABNZB2nz49O6yRvh26B9npACOK/nuky9/BlgEgDZ54Ga3qEAxdegEWv07Mi8h\n" +
            "aD5IS8Um3oR/zQRIx7UmRmg4TKmjUzBRMB0GA1UdDgQWBBTV1cFID7UISE7PLTBR\n" +
            "BfGbgkrMNzAfBgNVHSMEGDAWgBTV1cFID7UISE7PLTBRBfGbgkrMNzAPBgNVHRMB\n" +
            "Af8EBTADAQH/MAoGCCqGSM49BAMCA0cAMEQCIAIDAJvg0vd/ytrQVvEcSm6XTlB+\n" +
            "eQ6OFb9LbLYL9f+sAiAffoMbi4y/0YUSlTtz7as9S8/lciBF5VCUoVIKS+vX2g==\n" +
            "-----END CERTIFICATE-----\n";
}
