package dk.fido2603.mydog.managers;

import org.bukkit.configuration.file.FileConfiguration;

/** Validated, immutable throttling settings for exhaustive entity-region recovery. */
public record EntityRecoverySettings(long bytesPerSecond, int pauseMillisBetweenRegions) {
    static final String RATE_PATH = "Settings.Teleportation.RecoveryIO.MebibytesPerSecond";
    static final String PAUSE_PATH = "Settings.Teleportation.RecoveryIO.PauseMillisBetweenRegions";
    static final double DEFAULT_MIB_PER_SECOND = 2.0D;
    static final int DEFAULT_PAUSE_MILLIS = 25;
    private static final double MIN_MIB_PER_SECOND = 0.25D;
    private static final double MAX_MIB_PER_SECOND = 64.0D;
    private static final int MAX_PAUSE_MILLIS = 1_000;

    public static final EntityRecoverySettings DEFAULTS = from(DEFAULT_MIB_PER_SECOND, DEFAULT_PAUSE_MILLIS);

    public static Result load(FileConfiguration config) {
        Object rawRate = config.get(RATE_PATH);
        Object rawPause = config.get(PAUSE_PATH);
        Double rate = finiteNumber(rawRate);
        Integer pause = integer(rawPause);
        boolean repaired = rate == null || rate < MIN_MIB_PER_SECOND || rate > MAX_MIB_PER_SECOND
                || pause == null || pause < 0 || pause > MAX_PAUSE_MILLIS;
        return new Result(from(rate == null || rate < MIN_MIB_PER_SECOND || rate > MAX_MIB_PER_SECOND
                        ? DEFAULT_MIB_PER_SECOND : rate,
                pause == null || pause < 0 || pause > MAX_PAUSE_MILLIS ? DEFAULT_PAUSE_MILLIS : pause), repaired);
    }

    public void write(FileConfiguration config) {
        config.set(RATE_PATH, bytesPerSecond / (1024.0D * 1024.0D));
        config.set(PAUSE_PATH, pauseMillisBetweenRegions);
        config.setComments(RATE_PATH, java.util.List.of(
                "Kayıp köpek taramasının azami sıkıştırılmış disk okuma hızı (MiB/s).",
                "Düşük değer daha hafiftir fakat büyük dünyalarda arama daha uzun sürer. Geçerli aralık: 0.25-64."));
        config.setComments(PAUSE_PATH, java.util.List.of(
                "Her entity-region dosyasından sonra yalnızca arka plan işçisinin bekleyeceği süre.",
                "Sunucu thread'i bekletilmez. Geçerli aralık: 0-1000 ms."));
    }

    private static EntityRecoverySettings from(double mibPerSecond, int pauseMillis) {
        long bytes = Math.max(1L, Math.round(mibPerSecond * 1024.0D * 1024.0D));
        return new EntityRecoverySettings(bytes, pauseMillis);
    }

    private static Double finiteNumber(Object value) {
        if (!(value instanceof Number number)) return null;
        double parsed = number.doubleValue();
        return Double.isFinite(parsed) ? parsed : null;
    }

    private static Integer integer(Object value) {
        if (!(value instanceof Number number)) return null;
        double parsed = number.doubleValue();
        if (!Double.isFinite(parsed) || parsed != Math.rint(parsed)
                || parsed < Integer.MIN_VALUE || parsed > Integer.MAX_VALUE) return null;
        return (int) parsed;
    }

    public record Result(EntityRecoverySettings settings, boolean repaired) {
    }
}
