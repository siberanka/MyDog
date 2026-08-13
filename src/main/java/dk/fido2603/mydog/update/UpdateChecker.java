package dk.fido2603.mydog.update;

import dk.fido2603.mydog.MyDog;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class UpdateChecker implements AutoCloseable {
    public static final URI LATEST_RELEASE_URI = URI.create("https://api.github.com/repos/siberanka/MyDog/releases/latest");
    public static final URI RELEASES_URI = URI.create("https://github.com/siberanka/MyDog/releases");
    private static final int MAX_RESPONSE_BYTES = 65_536;
    private static final Pattern TAG_PATTERN = Pattern.compile("\\\"tag_name\\\"\\s*:\\s*\\\"([^\\\"\\\\]{1,128})\\\"");

    private final MyDog plugin;
    private final HttpClient client;
    private final ScheduledExecutorService scheduler;
    private final AtomicReference<Result> lastResult = new AtomicReference<>(Result.notChecked());
    private CompletableFuture<Result> activeRequest;

    public UpdateChecker(MyDog plugin) {
        this.plugin = plugin;
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, "MyDog-GuncellemeDenetimi");
            thread.setDaemon(true);
            return thread;
        };
        this.scheduler = Executors.newSingleThreadScheduledExecutor(factory);
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .executor(scheduler)
                .build();
    }

    public void start(long intervalHours) {
        checkNow();
        scheduler.scheduleWithFixedDelay(this::checkNow, intervalHours, intervalHours, TimeUnit.HOURS);
    }

    public synchronized CompletableFuture<Result> checkNow() {
        if (activeRequest != null && !activeRequest.isDone()) return activeRequest;

        HttpRequest request = HttpRequest.newBuilder(LATEST_RELEASE_URI)
                .timeout(Duration.ofSeconds(8))
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "siberanka/MyDog-" + plugin.getPluginMeta().getVersion())
                .GET()
                .build();

        activeRequest = client.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray())
                .thenApply(this::evaluate)
                .exceptionally(error -> {
                    Throwable cause = error.getCause() == null ? error : error.getCause();
                    plugin.getDiagnostics().errorRateLimited("update-check", TimeUnit.MINUTES.toMillis(5),
                            "UPDATE_CHECK_FAILED", "GitHub Releases güncelleme denetimi başarısız oldu.",
                            Map.of("endpoint", LATEST_RELEASE_URI, "error", safeMessage(error)), cause);
                    return Result.failed(safeMessage(error));
                })
                .whenComplete((result, error) -> {
                    if (result != null) {
                        Result previous = lastResult.getAndSet(result);
                        if (result.updateAvailable() && !result.equals(previous)) {
                            plugin.getLogger().warning("Yeni MyDog sürümü bulundu: " + result.latestVersion()
                                    + " (kurulu: " + plugin.getPluginMeta().getVersion() + "). " + RELEASES_URI);
                        } else if (result.failed()) {
                            plugin.logDebug("Güncelleme denetimi başarısız: " + result.error());
                        }
                    }
                });
        return activeRequest;
    }

    public Result getLastResult() {
        return lastResult.get();
    }

    private Result evaluate(HttpResponse<byte[]> response) {
        if (response.statusCode() == 404) {
            return Result.noRelease();
        }
        if (response.statusCode() != 200) {
            return Result.failed("GitHub HTTP " + response.statusCode());
        }
        byte[] body = response.body();
        if (body == null || body.length == 0 || body.length > MAX_RESPONSE_BYTES) {
            return Result.failed("GitHub yanıtı boş veya boyut sınırını aşıyor");
        }
        Optional<String> releaseTag = extractReleaseTag(new String(body, StandardCharsets.UTF_8));
        if (releaseTag.isEmpty()) {
            return Result.failed("GitHub yanıtında geçerli tag_name bulunamadı");
        }

        String latestTag = releaseTag.get();
        Optional<SemanticVersion> current = SemanticVersion.parse(plugin.getPluginMeta().getVersion());
        Optional<SemanticVersion> latest = SemanticVersion.parse(latestTag);
        if (current.isEmpty() || latest.isEmpty()) {
            return Result.failed("Sürüm etiketi SemVer biçiminde değil");
        }
        return latest.get().compareTo(current.get()) > 0
                ? Result.update(latestTag)
                : Result.current(latestTag);
    }

    private static String safeMessage(Throwable error) {
        Throwable cause = error.getCause() == null ? error : error.getCause();
        String message = cause.getMessage();
        return cause.getClass().getSimpleName() + (message == null ? "" : ": " + message);
    }

    static Optional<String> extractReleaseTag(String json) {
        if (json == null || json.length() > MAX_RESPONSE_BYTES) return Optional.empty();
        Matcher matcher = TAG_PATTERN.matcher(json);
        return matcher.find() ? Optional.of(matcher.group(1)) : Optional.empty();
    }

    @Override
    public void close() {
        scheduler.shutdownNow();
    }

    public record Result(boolean checked, boolean updateAvailable, boolean failed, String latestVersion, String error) {
        static Result notChecked() {
            return new Result(false, false, false, "", "");
        }

        static Result noRelease() {
            return new Result(true, false, false, "", "");
        }

        static Result current(String latestVersion) {
            return new Result(true, false, false, latestVersion, "");
        }

        static Result update(String latestVersion) {
            return new Result(true, true, false, latestVersion, "");
        }

        static Result failed(String error) {
            return new Result(true, false, true, "", error);
        }
    }
}
