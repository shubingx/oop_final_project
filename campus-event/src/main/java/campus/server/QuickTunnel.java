package campus.server;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 執行 Cloudflare 的 cloudflared，替這台伺服器開一個臨時的公開網址。 */
final class QuickTunnel implements AutoCloseable {

    private static final Logger LOGGER = Logger.getLogger("campus.server");
    /** 隨機網址都含有連字號；api.trycloudflare.com 是 Cloudflare 自己的服務。 */
    private static final Pattern ADDRESS =
            Pattern.compile("https://([a-z0-9]+(?:-[a-z0-9]+)+\\.trycloudflare\\.com)");
    private static final String CONNECTED = "Registered tunnel connection";
    private static final int START_SECONDS = 60;
    private static final int CONNECT_SECONDS = 20;

    private final Process process;
    private final CompletableFuture<String> address = new CompletableFuture<>();
    private final CompletableFuture<Void> connected = new CompletableFuture<>();
    private volatile boolean closing;

    private QuickTunnel(Process process) {
        this.process = process;
    }

    /**
     * 開啟對外網址並等它就緒。
     *
     * @param stopped 對外網址意外中斷時執行
     * @throws IOException 找不到 cloudflared，或無法開啟
     */
    static QuickTunnel open(String program, int port, Runnable stopped) throws IOException {
        // 這段只在本機內連線，憑證是伺服器自己產生的，所以不檢查發行機構；對外的憑證由 Cloudflare 提供。
        Process process = new ProcessBuilder(program, "tunnel", "--no-autoupdate",
                "--url", "https://localhost:" + port, "--no-tls-verify").redirectErrorStream(true).start();
        QuickTunnel tunnel = new QuickTunnel(process);
        Thread reader = new Thread(() -> tunnel.read(stopped), "tunnel");
        reader.setDaemon(true);
        reader.start();
        try {
            tunnel.address.get(START_SECONDS, TimeUnit.SECONDS);
            tunnel.waitForConnection();
            return tunnel;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            tunnel.close();
            throw new IOException("開啟對外網址時被中斷", e);
        } catch (ExecutionException | TimeoutException e) {
            tunnel.close();
            throw new IOException("無法開啟對外網址，請確認這台電腦能上網。明細在 data 資料夾的 server.log.0", e);
        }
    }

    /** 有網址不代表已經接通；等不到時仍然繼續，cloudflared 會自己重試。 */
    private void waitForConnection() throws InterruptedException {
        try {
            connected.get(CONNECT_SECONDS, TimeUnit.SECONDS);
        } catch (ExecutionException | TimeoutException e) {
            LOGGER.warning("還沒有接通 Cloudflare");
        }
    }

    /** 持續讀到結束；不讀的話，輸出塞滿後 cloudflared 會停住。 */
    private void read(Runnable stopped) {
        try (BufferedReader lines = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = lines.readLine()) != null) {
                LOGGER.info("cloudflared：" + line);
                Matcher matcher = ADDRESS.matcher(line);
                if (matcher.find()) {
                    address.complete(matcher.group(1));
                }
                if (line.contains(CONNECTED)) {
                    connected.complete(null);
                }
            }
        } catch (IOException e) {
            LOGGER.info("cloudflared 的輸出已中斷：" + e.getMessage());
        }
        IOException ended = new IOException("cloudflared 已結束");
        connected.completeExceptionally(ended);
        if (!address.completeExceptionally(ended) && !closing) {
            stopped.run();
        }
    }

    String getAddress() {
        return address.join();
    }

    boolean isConnected() {
        return connected.isDone() && !connected.isCompletedExceptionally();
    }

    @Override
    public void close() {
        closing = true;
        process.destroy();
    }

    /**
     * 找出 cloudflared。剛用 winget 安裝時，PATH 要重新開啟視窗才會更新，所以也找預設的安裝位置。
     *
     * @throws IOException 還沒有安裝
     */
    static String findProgram(Path directory) throws IOException {
        String configured = System.getProperty("campus.cloudflared");
        if (configured != null) {
            return configured;
        }
        boolean windows = System.getProperty("os.name").startsWith("Windows");
        String name = windows ? "cloudflared.exe" : "cloudflared";
        List<Path> candidates = new ArrayList<>();
        candidates.add(directory.resolveSibling(name));
        for (String folder : System.getenv().getOrDefault("PATH", "").split(File.pathSeparator)) {
            if (!folder.isBlank() && !folder.contains("\"")) {
                candidates.add(Path.of(folder.strip(), name));
            }
        }
        for (String variable : List.of("ProgramFiles(x86)", "ProgramFiles")) {
            if (System.getenv(variable) != null) {
                candidates.add(Path.of(System.getenv(variable), "cloudflared", name));
            }
        }
        if (System.getenv("LOCALAPPDATA") != null) {
            candidates.add(Path.of(System.getenv("LOCALAPPDATA"), "Microsoft", "WinGet", "Links", name));
        }
        return candidates.stream().filter(Files::isRegularFile).findFirst().map(Path::toString)
                .orElseThrow(() -> new IOException("找不到 cloudflared。"
                        + (windows ? "請執行 winget install --id Cloudflare.cloudflared，再重新開啟。" : "請先安裝它。")));
    }
}
