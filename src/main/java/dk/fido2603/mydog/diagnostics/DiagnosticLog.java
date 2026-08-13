package dk.fido2603.mydog.diagnostics;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

final class DiagnosticLog implements AutoCloseable {
    private static final int QUEUE_CAPACITY = 512;
    private static final int MAX_ENTRY_CHARS = 65_536;
    private static final String LINE_SEPARATOR = System.lineSeparator();

    private final Path file;
    private final long maxBytes;
    private final int retainedFiles;
    private final Clock clock;
    private final Consumer<String> fallback;
    private final ArrayBlockingQueue<String> queue = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final AtomicBoolean writeFailureReported = new AtomicBoolean();
    private final AtomicInteger droppedEntries = new AtomicInteger();
    private final Thread writer;

    DiagnosticLog(Path file, long maxBytes, int retainedFiles, Consumer<String> fallback) throws IOException {
        this(file, maxBytes, retainedFiles, fallback, Clock.systemUTC());
    }

    DiagnosticLog(Path file, long maxBytes, int retainedFiles, Consumer<String> fallback, Clock clock)
            throws IOException {
        if (maxBytes < 1_024L) throw new IllegalArgumentException("maxBytes en az 1024 olmalı");
        if (retainedFiles < 1 || retainedFiles > 10) {
            throw new IllegalArgumentException("retainedFiles 1-10 arasında olmalı");
        }
        this.file = validate(file);
        this.maxBytes = maxBytes;
        this.retainedFiles = retainedFiles;
        this.fallback = Objects.requireNonNull(fallback, "fallback");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.writer = new Thread(this::writeLoop, "MyDog-Diagnostics");
        this.writer.setDaemon(true);
        this.writer.start();
    }

    void write(Severity severity, String code, String message, Map<String, ?> context, Throwable throwable) {
        if (!running.get()) return;
        String entry = format(severity, code, message, context, throwable);
        if (!queue.offer(entry)) droppedEntries.incrementAndGet();
    }

    @Override
    public void close() {
        if (!running.compareAndSet(true, false)) return;
        writer.interrupt();
        try {
            writer.join(5_000L);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private String format(Severity severity, String code, String message, Map<String, ?> suppliedContext,
                          Throwable throwable) {
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("thread", Thread.currentThread().getName());
        if (suppliedContext != null) context.putAll(suppliedContext);

        StringBuilder output = new StringBuilder(512);
        output.append('[').append(DateTimeFormatter.ISO_INSTANT.format(Instant.now(clock))).append("] [")
                .append(severity).append("] [").append(clean(code)).append("] ")
                .append(clean(message)).append(LINE_SEPARATOR);
        context.forEach((key, value) -> output.append("  ").append(clean(key)).append(" = ")
                .append(clean(String.valueOf(value))).append(LINE_SEPARATOR));
        if (throwable != null) {
            StringWriter stack = new StringWriter();
            throwable.printStackTrace(new PrintWriter(stack));
            output.append("  stacktrace:").append(LINE_SEPARATOR).append(stack);
        }
        output.append(LINE_SEPARATOR);
        if (output.length() <= MAX_ENTRY_CHARS) return output.toString();
        return output.substring(0, MAX_ENTRY_CHARS)
                + LINE_SEPARATOR + "  ... girdi güvenli boyut sınırında kesildi ..."
                + LINE_SEPARATOR + LINE_SEPARATOR;
    }

    private void writeLoop() {
        while (running.get() || !queue.isEmpty()) {
            try {
                String entry = queue.poll(500L, TimeUnit.MILLISECONDS);
                if (entry == null) continue;
                int dropped = droppedEntries.getAndSet(0);
                if (dropped > 0) {
                    append(format(Severity.WARN, "DIAGNOSTIC_QUEUE_OVERFLOW",
                            "Tanılama kuyruğu dolduğu için bazı kayıtlar atlandı.",
                            Map.of("droppedEntries", dropped), null));
                }
                append(entry);
            } catch (InterruptedException ignored) {
                // close() kuyruğun kalanını boşaltmak için worker'ı uyandırır.
            } catch (IOException exception) {
                if (writeFailureReported.compareAndSet(false, true)) {
                    fallback.accept("error.log yazılamadı: " + exception.getMessage());
                }
            }
        }
    }

    private void append(String entry) throws IOException {
        Path safeFile = validate(file);
        byte[] encoded = entry.getBytes(StandardCharsets.UTF_8);
        if (Files.exists(safeFile, LinkOption.NOFOLLOW_LINKS)
                && Files.size(safeFile) + encoded.length > maxBytes) {
            rotate();
        }
        Files.write(safeFile, encoded, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        writeFailureReported.set(false);
    }

    private void rotate() throws IOException {
        for (int index = retainedFiles; index >= 1; index--) {
            Path source = index == 1 ? file : archive(index - 1);
            if (!Files.exists(source, LinkOption.NOFOLLOW_LINKS)) continue;
            if (Files.isSymbolicLink(source)) throw new IOException("Tanılama arşivi sembolik bağlantı olamaz");
            Files.move(source, archive(index), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private Path archive(int index) {
        return file.resolveSibling(file.getFileName() + "." + index);
    }

    private static Path validate(Path path) throws IOException {
        Path normalized = path.toAbsolutePath().normalize();
        Path parent = normalized.getParent();
        if (parent == null) throw new IOException("Tanılama dosyasının üst dizini yok");
        Files.createDirectories(parent);
        if (Files.isSymbolicLink(normalized)) throw new IOException("error.log sembolik bağlantı olamaz");
        return normalized;
    }

    private static String clean(String value) {
        if (value == null) return "null";
        return value.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ');
    }

    enum Severity {
        INFO, WARN, ERROR
    }
}
