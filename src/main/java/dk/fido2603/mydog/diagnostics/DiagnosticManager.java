package dk.fido2603.mydog.diagnostics;

import com.destroystokyo.paper.event.server.ServerExceptionEvent;
import com.destroystokyo.paper.exception.ServerException;
import com.destroystokyo.paper.exception.ServerPluginException;
import dk.fido2603.mydog.MyDog;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class DiagnosticManager implements Listener, AutoCloseable {
    private static final long MAX_LOG_BYTES = 4L * 1_024L * 1_024L;
    private static final int RETAINED_LOGS = 3;
    private static final String PROJECT_PACKAGE = "dk.fido2603.mydog";

    private final MyDog plugin;
    private final DiagnosticLog log;
    private final Map<String, Long> lastOccurrence = new ConcurrentHashMap<>();

    public DiagnosticManager(MyDog plugin) {
        this.plugin = plugin;
        Path file = plugin.getDataFolder().toPath().resolve("error.log");
        try {
            this.log = new DiagnosticLog(file, MAX_LOG_BYTES, RETAINED_LOGS,
                    message -> plugin.getLogger().severe(message));
        } catch (IOException exception) {
            throw new IllegalStateException("error.log başlatılamadı", exception);
        }
        session("PLUGIN_SESSION_START", "MyDog tanılama oturumu başlatıldı.");
    }

    public void info(String code, String message, Map<String, ?> context) {
        log.write(DiagnosticLog.Severity.INFO, code, message, context, null);
    }

    public void warning(String code, String message, Map<String, ?> context) {
        log.write(DiagnosticLog.Severity.WARN, code, message, context, null);
    }

    public void infoRateLimited(String identity, long intervalMillis, String code, String message,
                                Map<String, ?> context) {
        long now = System.currentTimeMillis();
        Long previous = lastOccurrence.put(identity, now);
        if (previous == null || now - previous >= intervalMillis) info(code, message, context);
    }

    public void warningRateLimited(String identity, long intervalMillis, String code, String message,
                                   Map<String, ?> context) {
        long now = System.currentTimeMillis();
        Long previous = lastOccurrence.put(identity, now);
        if (previous == null || now - previous >= intervalMillis) warning(code, message, context);
    }

    public void error(String code, String message, Map<String, ?> context, Throwable throwable) {
        log.write(DiagnosticLog.Severity.ERROR, code, message, context, throwable);
    }

    public void errorRateLimited(String identity, long intervalMillis, String code, String message,
                                 Map<String, ?> context, Throwable throwable) {
        long now = System.currentTimeMillis();
        Long previous = lastOccurrence.put(identity, now);
        if (previous == null || now - previous >= intervalMillis) error(code, message, context, throwable);
    }

    public void environmentSnapshot() {
        session("PLUGIN_ENVIRONMENT", "Sunucu ve eklenti ortamı kaydedildi.");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onServerException(ServerExceptionEvent event) {
        ServerException exception = event.getException();
        if (!isRelated(exception, plugin)) return;
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("paperExceptionType", exception.getClass().getName());
        if (exception instanceof ServerPluginException pluginException
                && pluginException.getResponsiblePlugin() != null) {
            context.put("responsiblePlugin", pluginException.getResponsiblePlugin().getName());
            context.put("responsiblePluginVersion",
                    pluginException.getResponsiblePlugin().getPluginMeta().getVersion());
        }
        error("PAPER_SERVER_EXCEPTION", "Paper, MyDog ile ilişkili yakalanmamış bir hata bildirdi.",
                context, exception);
    }

    @Override
    public void close() {
        session("PLUGIN_SESSION_END", "MyDog tanılama oturumu kapatıldı.");
        log.close();
    }

    static boolean isRelated(Throwable throwable, Plugin plugin) {
        for (Throwable current = throwable; current != null; current = current.getCause()) {
            if (current instanceof ServerPluginException pluginException
                    && pluginException.getResponsiblePlugin() == plugin) return true;
            for (StackTraceElement element : current.getStackTrace()) {
                if (element.getClassName().startsWith(PROJECT_PACKAGE + ".")) return true;
            }
        }
        return false;
    }

    private void session(String code, String message) {
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("myDogVersion", plugin.getPluginMeta().getVersion());
        context.put("server", plugin.getServer().getName() + " " + plugin.getServer().getVersion());
        context.put("bukkitVersion", plugin.getServer().getBukkitVersion());
        context.put("java", System.getProperty("java.version") + " / " + System.getProperty("java.vendor"));
        context.put("os", System.getProperty("os.name") + " " + System.getProperty("os.version")
                + " " + System.getProperty("os.arch"));
        context.put("plugins", Arrays.stream(plugin.getServer().getPluginManager().getPlugins())
                .sorted(Comparator.comparing(Plugin::getName, String.CASE_INSENSITIVE_ORDER))
                .map(installed -> installed.getName() + "@" + installed.getPluginMeta().getVersion()
                        + "[" + (installed.isEnabled() ? "enabled" : "disabled") + "]")
                .toList());
        info(code, message, context);
    }
}
