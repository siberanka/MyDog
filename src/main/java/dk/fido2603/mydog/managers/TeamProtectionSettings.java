package dk.fido2603.mydog.managers;

import org.bukkit.configuration.file.FileConfiguration;

import java.util.List;

/** Validated, reloadable switches for optional team and clan integrations. */
public record TeamProtectionSettings(boolean enabled, boolean betterTeams, boolean simpleClans,
                                     boolean towny, boolean scoreboard) {
    private static final String ROOT = "Compatibility.TeamProtection";
    public static final TeamProtectionSettings DEFAULTS = new TeamProtectionSettings(true, true, true, true, true);

    public static Result load(FileConfiguration config) {
        MutableRepair repair = new MutableRepair();
        TeamProtectionSettings settings = new TeamProtectionSettings(
                readBoolean(config, ROOT + ".Enabled", DEFAULTS.enabled, repair),
                readBoolean(config, ROOT + ".BetterTeams", DEFAULTS.betterTeams, repair),
                readBoolean(config, ROOT + ".SimpleClans", DEFAULTS.simpleClans, repair),
                readBoolean(config, ROOT + ".Towny", DEFAULTS.towny, repair),
                readBoolean(config, ROOT + ".ScoreboardFallback", DEFAULTS.scoreboard, repair));
        return new Result(settings, repair.repaired);
    }

    public void write(FileConfiguration config) {
        config.set(ROOT + ".Enabled", enabled);
        config.set(ROOT + ".BetterTeams", betterTeams);
        config.set(ROOT + ".SimpleClans", simpleClans);
        config.set(ROOT + ".Towny", towny);
        config.set(ROOT + ".ScoreboardFallback", scoreboard);
        config.setComments(ROOT, List.of(
                "Köpekler ile oyuncular arasındaki takım/klan dost ateşi koruması.",
                "Sağlayıcının kendi PvP/dost ateşi ayarı açıksa saldırıya izin verilir.",
                "Denetimler yalnızca hedef veya hasar olayı oluştuğunda çalışır; periyodik tarama yapılmaz."));
        config.setComments(ROOT + ".ScoreboardFallback", List.of(
                "Bilinen entegrasyon karar vermediyse Vanilla scoreboard takımının friendlyFire ayarını uygular."));
    }

    private static boolean readBoolean(FileConfiguration config, String path, boolean fallback,
                                       MutableRepair repair) {
        Object supplied = config.get(path);
        if (supplied instanceof Boolean value) return value;
        repair.repaired = true;
        return fallback;
    }

    public record Result(TeamProtectionSettings settings, boolean repaired) {
    }

    private static final class MutableRepair {
        private boolean repaired;
    }
}
