package ua.kyrylo.skyblockua;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModOrigin;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/*
 * Оновлення мода з GitHub Releases (репозиторій REPO).
 *
 * 1. Перевірка: запит до api.github.com/repos/REPO/releases/latest. З відповіді беремо
 *    tag_name (v1.0.6) і .jar-файл релізу, зібраний для тієї ж версії Minecraft
 *    (у назві той самий суфікс, що й у нашої версії, наприклад +mc26.2).
 * 2. Завантаження: jar кладемо в config/skyblockua/update/, звіряємо SHA-256 з полем digest,
 *    яке віддає GitHub, і перевіряємо, що всередині справді SkyBlock UA новішої версії.
 * 3. Заміна: поки гра працює, Windows не дає видалити jar, з якого її запущено. Тому старий jar
 *    міняємо на новий, коли гра закривається: на Windows запускаємо прихований скрипт PowerShell,
 *    який чекає завершення процесу гри, видаляє старий jar і переносить новий у mods.
 *    На Linux і macOS відкритий файл видаляти можна, тож там міняємо прямо під час виходу.
 *    Два jar з однаковим id у mods Fabric не запустить, тому до заміни новий файл лежить окремо.
 *
 * Усі мережеві запити йдуть в окремих потоках, гра на них не чекає.
 */
public final class Updater {

    public static final String REPO = "gianxdd3035/skyblock_ua";
    public static final String RELEASES_URL = "https://github.com/" + REPO + "/releases";
    private static final URI LATEST_API = URI.create("https://api.github.com/repos/" + REPO + "/releases/latest");
    private static final long RECHECK_MS = 10 * 60 * 1000L;
    private static final long MAX_JAR_BYTES = 64L * 1024 * 1024;

    public enum State { IDLE, CHECKING, UP_TO_DATE, AVAILABLE, DOWNLOADING, READY, FAILED }

    private static volatile State state = State.IDLE;
    private static volatile String latest;
    private static volatile String releaseUrl = RELEASES_URL;
    private static volatile String assetUrl;
    private static volatile String assetName;
    private static volatile String assetSha256;
    private static volatile long assetSize = -1;
    private static volatile String error;
    private static volatile int progress;
    private static volatile long checkedAt;
    private static volatile Path downloaded;

    private static boolean swapArmed;
    private static boolean notified;
    private static int joinTicks;
    private static HttpClient http;

    private Updater() {
    }

    /* ---------------- стан для меню ---------------- */

    public static State state() {
        return state;
    }

    public static String latest() {
        return latest;
    }

    public static String error() {
        return error;
    }

    public static int progress() {
        return progress;
    }

    public static String releaseUrl() {
        return releaseUrl;
    }

    /* Повна версія мода, наприклад 1.0.5+mc26.2. */
    public static String currentVersion() {
        return FabricLoader.getInstance().getModContainer(SkyblockUa.MOD_ID)
                .map(m -> m.getMetadata().getVersion().getFriendlyString())
                .orElse("0");
    }

    /* Версія без суфікса Minecraft: 1.0.5. */
    public static String currentPlain() {
        return plain(currentVersion());
    }

    /*
     * Чи може мод сам замінити свій jar. Ні, якщо гра запущена з IDE (там мод не jar-файл)
     * або jar не вдалося знайти.
     */
    public static boolean canSelfUpdate() {
        return currentJar() != null;
    }

    /* ---------------- запуск гри ---------------- */

    /*
     * Викликається один раз під час запуску. Якщо минулого разу оновлення завантажилося,
     * але не встановилося (наприклад, гру закрили через диспетчер задач), знову готуємо заміну.
     * Застарілі файли з папки update прибираємо.
     */
    public static void init() {
        try {
            Path dir = updateDir();
            if (Files.isDirectory(dir)) {
                String mine = currentPlain();
                try (DirectoryStream<Path> files = Files.newDirectoryStream(dir)) {
                    for (Path f : files) {
                        String name = f.getFileName().toString();
                        if (name.equals("install.log")) {
                            for (String line : Files.readAllLines(f, StandardCharsets.ISO_8859_1)) {
                                SkyblockUa.LOGGER.info("Previous update: {}", line);
                            }
                            Files.deleteIfExists(f);
                            continue;
                        }
                        if (name.endsWith(".part") || name.equals("install.ps1")) {
                            Files.deleteIfExists(f);
                            continue;
                        }
                        if (!name.endsWith(".jar")) continue;
                        String v = jarVersion(f);
                        if (v != null && compareVersions(plain(v), mine) > 0 && downloaded == null && canSelfUpdate()) {
                            downloaded = f;
                            latest = plain(v);
                            state = State.READY;
                            armSwap();
                        } else {
                            Files.deleteIfExists(f);
                        }
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            SkyblockUa.LOGGER.warn("Could not inspect update folder", e);
        }
        if (Config.get().checkUpdates) checkAsync(false);
    }

    /* ---------------- перевірка ---------------- */

    /* Перевірити оновлення у фоні. force=false не ходить на GitHub частіше ніж раз на 10 хвилин. */
    public static void checkAsync(boolean force) {
        State s = state;
        if (s == State.CHECKING || s == State.DOWNLOADING || s == State.READY) return;
        if (!force && checkedAt != 0 && System.currentTimeMillis() - checkedAt < RECHECK_MS) return;
        if (force) checkedAt = 0;
        state = State.CHECKING;
        background(Updater::checkNow);
    }

    /*
     * Перевірка з очікуванням відповіді. Викликається лише з фонових потоків
     * (нашого або Mod Menu). Свіжий результат повторно не запитує.
     */
    public static synchronized State checkNow() {
        State s = state;
        if (s == State.READY || s == State.DOWNLOADING) return s;
        if ((s == State.AVAILABLE || s == State.UP_TO_DATE) && System.currentTimeMillis() - checkedAt < RECHECK_MS) return s;
        state = State.CHECKING;
        error = null;
        try {
            HttpRequest request = HttpRequest.newBuilder(LATEST_API)
                    .timeout(Duration.ofSeconds(15))
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "SkyBlockUA/" + currentPlain())
                    .GET()
                    .build();
            HttpResponse<String> response = http().send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int code = response.statusCode();
            if (code == 404) throw new Fail("на GitHub ще немає жодного релізу");
            if (code == 403 || code == 429) throw new Fail("GitHub тимчасово обмежив запити, спробуй пізніше");
            if (code != 200) throw new Fail("GitHub відповів кодом " + code);

            JsonObject release = JsonParser.parseString(response.body()).getAsJsonObject();
            String tag = str(release, "tag_name");
            if (tag == null) throw new Fail("незрозуміла відповідь GitHub");
            String html = str(release, "html_url");
            if (html != null && html.startsWith("https://github.com/")) releaseUrl = html;
            latest = plain(tag);
            checkedAt = System.currentTimeMillis();

            if (compareVersions(latest, currentPlain()) <= 0) {
                state = State.UP_TO_DATE;
                return state;
            }
            if (!pickAsset(release)) {
                throw new Fail("у релізі " + latest + " немає файлу для твоєї версії Minecraft");
            }
            if (Config.get().autoUpdate && canSelfUpdate()) {
                startDownload();
            } else {
                state = State.AVAILABLE;
            }
        } catch (Fail f) {
            error = f.getMessage();
            state = State.FAILED;
        } catch (IOException | RuntimeException e) {
            SkyblockUa.LOGGER.warn("Update check failed", e);
            error = "немає зв'язку з GitHub";
            state = State.FAILED;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            error = "перевірку перервано";
            state = State.FAILED;
        }
        return state;
    }

    /* Шукаємо в релізі jar для нашої версії Minecraft (без -sources і -dev). */
    private static boolean pickAsset(JsonObject release) {
        String suffix = mcSuffix(currentVersion());
        JsonArray assets = release.has("assets") && release.get("assets").isJsonArray() ? release.getAsJsonArray("assets") : new JsonArray();
        for (JsonElement el : assets) {
            if (!el.isJsonObject()) continue;
            JsonObject a = el.getAsJsonObject();
            String name = str(a, "name");
            String url = str(a, "browser_download_url");
            if (name == null || url == null || !name.endsWith(".jar")) continue;
            if (name.contains("-sources") || name.contains("-dev")) continue;
            if (suffix != null && !name.contains(suffix)) continue;
            if (!url.startsWith("https://github.com/" + REPO + "/releases/download/")) continue;
            String digest = str(a, "digest");
            assetName = name.replaceAll("[\\\\/:*?\"<>|]", "_");
            assetUrl = url;
            assetSha256 = digest != null && digest.startsWith("sha256:") ? digest.substring(7) : null;
            assetSize = a.has("size") && a.get("size").isJsonPrimitive() ? a.get("size").getAsLong() : -1;
            return true;
        }
        return false;
    }

    /* ---------------- завантаження ---------------- */

    /* Кнопка «Оновити»: завантажити знайдену версію у фоні. */
    public static synchronized void downloadAsync() {
        if (state != State.AVAILABLE || assetUrl == null || !canSelfUpdate()) return;
        startDownload();
    }

    private static void startDownload() {
        state = State.DOWNLOADING;
        progress = 0;
        background(Updater::download);
    }

    private static void download() {
        Path dir = updateDir();
        Path part = dir.resolve(assetName + ".part");
        Path out = dir.resolve(assetName);
        try {
            Files.createDirectories(dir);
            HttpRequest request = HttpRequest.newBuilder(URI.create(assetUrl))
                    .timeout(Duration.ofMinutes(3))
                    .header("Accept", "application/octet-stream")
                    .header("User-Agent", "SkyBlockUA/" + currentPlain())
                    .GET()
                    .build();
            HttpResponse<InputStream> response = http().send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) {
                response.body().close();
                throw new Fail("не вдалося завантажити файл (код " + response.statusCode() + ")");
            }
            long total = assetSize > 0 ? assetSize : response.headers().firstValueAsLong("Content-Length").orElse(-1);
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            try (InputStream in = response.body(); OutputStream os = Files.newOutputStream(part)) {
                byte[] buf = new byte[16384];
                long done = 0;
                int n;
                while ((n = in.read(buf)) > 0) {
                    os.write(buf, 0, n);
                    sha.update(buf, 0, n);
                    done += n;
                    if (done > MAX_JAR_BYTES) throw new Fail("файл завеликий");
                    if (total > 0) progress = (int) Math.min(99, done * 100 / total);
                }
            }
            String hex = HexFormat.of().formatHex(sha.digest());
            if (assetSha256 != null && !assetSha256.equalsIgnoreCase(hex)) {
                throw new Fail("контрольна сума файлу не збігається");
            }
            String v = jarVersion(part);
            if (v == null) throw new Fail("завантажений файл — не SkyBlock UA");
            if (compareVersions(plain(v), currentPlain()) <= 0) {
                throw new Fail("у релізі " + latest + " лежить стара версія мода (" + plain(v) + ")");
            }
            Files.move(part, out, StandardCopyOption.REPLACE_EXISTING);
            downloaded = out;
            progress = 100;
            state = State.READY;
            armSwap();
        } catch (Fail f) {
            error = f.getMessage();
            state = State.FAILED;
        } catch (Exception e) {
            SkyblockUa.LOGGER.warn("Update download failed", e);
            error = "не вдалося завантажити оновлення";
            state = State.FAILED;
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
        } finally {
            try {
                Files.deleteIfExists(part);
            } catch (IOException ignored) {
            }
        }
    }

    /* Версія з fabric.mod.json усередині jar або null, якщо це не наш мод. */
    private static String jarVersion(Path jar) {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry entry = zip.getEntry("fabric.mod.json");
            if (entry == null) return null;
            try (Reader r = new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8)) {
                JsonObject meta = JsonParser.parseReader(r).getAsJsonObject();
                if (!SkyblockUa.MOD_ID.equals(str(meta, "id"))) return null;
                return str(meta, "version");
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /* ---------------- заміна jar під час виходу з гри ---------------- */

    private static synchronized void armSwap() {
        if (swapArmed) return;
        swapArmed = true;
        /* Запасний варіант: якщо подія закриття клієнта не спрацювала, заміна запуститься тут. */
        Runtime.getRuntime().addShutdownHook(new Thread(Updater::swapOnExit, "SkyBlock UA update"));
    }

    /* Викликається, коли гра закривається (ClientLifecycleEvents.CLIENT_STOPPING). */
    public static void onClientStopping() {
        if (swapArmed) swapOnExit();
    }

    private static final java.util.concurrent.atomic.AtomicBoolean SWAPPED = new java.util.concurrent.atomic.AtomicBoolean();

    private static void swapOnExit() {
        if (!SWAPPED.compareAndSet(false, true)) return;
        Path neu = downloaded;
        Path old = currentJar();
        if (neu == null || old == null || !Files.isRegularFile(neu)) return;
        Path target = old.resolveSibling(neu.getFileName().toString());
        try {
            if (isWindows()) {
                /*
                 * Скрипт кладемо поруч із новим jar і запускаємо прихованим PowerShell.
                 * Він чекає, поки процес гри завершиться, видаляє старий jar (кілька спроб,
                 * якщо файл ще зайнятий), переносить новий у mods, пише результат у install.log
                 * і видаляє сам себе. Під час наступного запуску мод перепише цей лог у latest.log.
                 */
                Path dir = updateDir();
                Path script = dir.resolve("install.ps1");
                String ps = String.join("\r\n",
                        "$p = " + ProcessHandle.current().pid(),
                        "$old = " + psQuote(old),
                        "$new = " + psQuote(neu),
                        "$dst = " + psQuote(target),
                        "$log = " + psQuote(dir.resolve("install.log")),
                        "while (Get-Process -Id $p -ErrorAction SilentlyContinue) { Start-Sleep -Milliseconds 300 }",
                        "Start-Sleep -Milliseconds 700",
                        "for ($i = 0; $i -lt 40; $i++) {",
                        "  try { if (Test-Path -LiteralPath $old) { Remove-Item -LiteralPath $old -Force -ErrorAction Stop }; break }",
                        "  catch { Start-Sleep -Milliseconds 500 }",
                        "}",
                        "if (Test-Path -LiteralPath $old) {",
                        "  Add-Content -LiteralPath $log -Value \"$(Get-Date -Format s) could not delete old jar: $old\"",
                        "} else {",
                        "  try {",
                        "    Move-Item -LiteralPath $new -Destination $dst -Force -ErrorAction Stop",
                        "    Add-Content -LiteralPath $log -Value \"$(Get-Date -Format s) installed $dst\"",
                        "  } catch {",
                        "    Add-Content -LiteralPath $log -Value \"$(Get-Date -Format s) could not move new jar: $_\"",
                        "  }",
                        "}",
                        "Remove-Item -LiteralPath $MyInvocation.MyCommand.Path -Force -ErrorAction SilentlyContinue",
                        "");
                Files.writeString(script, "\uFEFF" + ps, StandardCharsets.UTF_8);
                ProcessBuilder pb = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive",
                        "-ExecutionPolicy", "Bypass", "-WindowStyle", "Hidden", "-File", script.toAbsolutePath().toString());
                pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
                pb.redirectError(ProcessBuilder.Redirect.DISCARD);
                Process process = pb.start();
                process.getOutputStream().close();
            } else {
                Files.deleteIfExists(old);
                Files.move(neu, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Throwable t) {
            System.err.println("[SkyBlock UA] Could not install update: " + t);
        }
    }

    private static String psQuote(Path p) {
        return "'" + p.toAbsolutePath().toString().replace("'", "''") + "'";
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    /* jar, з якого завантажено мод, або null (запуск з IDE, вкладений jar тощо). */
    private static Path currentJar() {
        try {
            if (FabricLoader.getInstance().isDevelopmentEnvironment()) return null;
            ModContainer mod = FabricLoader.getInstance().getModContainer(SkyblockUa.MOD_ID).orElse(null);
            if (mod == null) return null;
            ModOrigin origin = mod.getOrigin();
            if (origin.getKind() != ModOrigin.Kind.PATH) return null;
            for (Path p : origin.getPaths()) {
                if (Files.isRegularFile(p) && p.getFileName().toString().endsWith(".jar")) return p;
            }
        } catch (RuntimeException e) {
            SkyblockUa.LOGGER.warn("Could not find mod jar", e);
        }
        return null;
    }

    /* ---------------- повідомлення в чаті ---------------- */

    /* Після /ukr update написати в чат результат перевірки, щойно він буде. */
    public static void reportResultInChat() {
        reportResult = true;
    }

    private static volatile boolean reportResult;

    /*
     * Раз за запуск, через 5 секунд після входу у світ, пишемо в чат про нову версію,
     * щоб повідомлення не загубилося серед привітань сервера.
     */
    public static void tick(Minecraft client) {
        if (client.player == null) {
            joinTicks = 0;
            return;
        }
        State s = state;
        if (reportResult) {
            if (s == State.CHECKING || s == State.IDLE) return;
            reportResult = false;
            notified = true;
            post(client, s);
            return;
        }
        if (notified || (s != State.AVAILABLE && s != State.READY)) return;
        if (++joinTicks < 100) return;
        notified = true;
        post(client, s);
    }

    private static void post(Minecraft client, State s) {
        MutableComponent msg = Component.literal("§6[SkyBlock UA] ");
        switch (s) {
            case READY -> msg.append(Component.literal("§aОновлення " + latest + " завантажено, воно встановиться, коли закриєш гру."));
            case DOWNLOADING -> msg.append(Component.literal("§eЗавантажую версію " + latest + "… Вона встановиться, коли закриєш гру."));
            case UP_TO_DATE -> msg.append(Component.literal("§aУ тебе остання версія (" + currentPlain() + ")."));
            case FAILED -> msg.append(Component.literal("§cНе вдалося перевірити оновлення: " + error + "."));
            default -> {
                msg.append(Component.literal("§eВийшла нова версія §a" + latest + "§e (у тебе " + currentPlain() + "). "));
                if (canSelfUpdate()) msg.append(link("[Оновити]", new ClickEvent.RunCommand("/ukr update"))).append(Component.literal(" "));
                msg.append(link("[Що нового]", new ClickEvent.OpenUrl(URI.create(releaseUrl))));
                msg.append(Component.literal(" §7або /skyblockua"));
            }
        }
        client.gui.hud.getChat().addClientSystemMessage(msg);
    }

    private static Component link(String text, ClickEvent click) {
        return Component.literal(text).setStyle(Style.EMPTY
                .withColor(ChatFormatting.AQUA)
                .withUnderlined(true)
                .withClickEvent(click));
    }

    /* ---------------- допоміжне ---------------- */

    private static Path updateDir() {
        return Config.dir().resolve("update");
    }

    private static synchronized HttpClient http() {
        if (http == null) {
            http = HttpClient.newBuilder()
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .connectTimeout(Duration.ofSeconds(10))
                    .build();
        }
        return http;
    }

    private static void background(Runnable task) {
        Thread t = new Thread(task, "SkyBlock UA updater");
        t.setDaemon(true);
        t.start();
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
    }

    /* "v1.0.6" і "1.0.6+mc26.2" -> "1.0.6". */
    static String plain(String v) {
        String s = v.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        int plus = s.indexOf('+');
        return plus >= 0 ? s.substring(0, plus) : s;
    }

    /* "1.0.5+mc26.2" -> "+mc26.2", без суфікса -> null. */
    static String mcSuffix(String v) {
        int i = v.indexOf("+mc");
        return i < 0 ? null : v.substring(i);
    }

    /* Порівняння версій за числами: 1.0.10 > 1.0.9. */
    static int compareVersions(String a, String b) {
        String[] x = a.split("[.\\-]");
        String[] y = b.split("[.\\-]");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? leadingNumber(x[i]) : 0;
            int q = i < y.length ? leadingNumber(y[i]) : 0;
            if (p != q) return Integer.compare(p, q);
        }
        return 0;
    }

    private static int leadingNumber(String s) {
        int n = 0;
        for (int i = 0; i < s.length() && i < 9 && Character.isDigit(s.charAt(i)); i++) {
            n = n * 10 + (s.charAt(i) - '0');
        }
        return n;
    }

    private static final class Fail extends Exception {
        Fail(String message) {
            super(message, null, false, false);
        }
    }
}
