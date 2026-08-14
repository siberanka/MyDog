package dk.fido2603.mydog.managers;

import dk.fido2603.mydog.MyDog;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.HandlerList;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scoreboard.Team;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Resolves optional team APIs only at plugin lifecycle boundaries and consults them only for real combat events.
 * Bukkit entities and third-party APIs remain on the event thread; this manager performs no I/O or polling.
 */
public final class TeamProtectionManager implements Listener {
    private static final long WARNING_INTERVAL_MILLIS = 60_000L;
    private static final Set<String> INTEGRATION_NAMES = Set.of("betterteams", "simpleclans", "towny");

    private final MyDog plugin;
    private volatile TeamProtectionSettings settings = TeamProtectionSettings.DEFAULTS;
    private volatile List<PolicyProvider> providers = List.of();
    private boolean started;

    public TeamProtectionManager(MyDog plugin) {
        this.plugin = plugin;
    }

    public void start() {
        if (started) return;
        started = true;
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        refresh(null);
    }

    public void reload(TeamProtectionSettings settings) {
        this.settings = settings == null ? TeamProtectionSettings.DEFAULTS : settings;
        if (started) refresh(null);
    }

    public void shutdown() {
        started = false;
        providers = List.of();
        HandlerList.unregisterAll(this);
    }

    /** Returns true when at least one authoritative provider forbids combat between these players. */
    public boolean preventsCombat(OfflinePlayer attacker, OfflinePlayer victim) {
        TeamProtectionSettings current = settings;
        if (!current.enabled() || attacker == null || victim == null
                || attacker.getUniqueId().equals(victim.getUniqueId())) {
            return false;
        }

        boolean explicitlyAllowed = false;
        for (PolicyProvider provider : providers) {
            Decision decision = provider.decide(attacker, victim);
            if (decision == Decision.DENY) return true;
            if (decision == Decision.ALLOW) explicitlyAllowed = true;
        }
        if (explicitlyAllowed || !current.scoreboard()) return false;
        return scoreboardDecision(attacker, victim) == Decision.DENY;
    }

    @EventHandler
    public void onPluginEnable(PluginEnableEvent event) {
        if (isIntegration(event.getPlugin())) refresh(null);
    }

    @EventHandler
    public void onPluginDisable(PluginDisableEvent event) {
        if (isIntegration(event.getPlugin())) refresh(event.getPlugin());
    }

    private void refresh(Plugin excluded) {
        if (!started) return;
        TeamProtectionSettings current = settings;
        if (!current.enabled()) {
            providers = List.of();
            return;
        }

        List<PolicyProvider> detected = new ArrayList<>(3);
        addProvider(detected, "BetterTeams", current.betterTeams(), excluded, BetterTeamsProvider::new);
        addProvider(detected, "SimpleClans", current.simpleClans(), excluded, SimpleClansProvider::new);
        addProvider(detected, "Towny", current.towny(), excluded, TownyProvider::new);
        providers = List.copyOf(detected);

        plugin.getDiagnostics().infoRateLimited("team-protection-providers", 10_000L,
                "TEAM_PROTECTION_REFRESHED", "Takım/klan dost ateşi sağlayıcıları yenilendi.",
                Map.of("providers", detected.stream().map(PolicyProvider::name).toList(),
                        "scoreboardFallback", current.scoreboard()));
    }

    private void addProvider(List<PolicyProvider> target, String pluginName, boolean configured, Plugin excluded,
                             ProviderFactory factory) {
        if (!configured) return;
        Plugin dependency = plugin.getServer().getPluginManager().getPlugin(pluginName);
        if (dependency == null || dependency == excluded || !dependency.isEnabled()) return;
        try {
            target.add(factory.create(dependency));
        } catch (ReflectiveOperationException | LinkageError exception) {
            integrationFailure(pluginName, dependency, exception);
            target.add(new FailedProvider(pluginName, dependency));
        }
    }

    private boolean isIntegration(Plugin dependency) {
        return dependency != null && INTEGRATION_NAMES.contains(dependency.getName().toLowerCase(Locale.ROOT));
    }

    private Decision scoreboardDecision(OfflinePlayer attacker, OfflinePlayer victim) {
        Player attackingPlayer = attacker.getPlayer();
        Player victimPlayer = victim.getPlayer();
        if (attackingPlayer == null || victimPlayer == null) return Decision.ABSTAIN;

        Team attackerTeam = entryTeam(attackingPlayer);
        Team victimTeam = entryTeam(victimPlayer);
        if (attackerTeam == null || victimTeam == null) {
            return Decision.ABSTAIN;
        }
        boolean sameTeam = attackerTeam.equals(victimTeam)
                || (attackerTeam.getName().equals(victimTeam.getName())
                && attackerTeam.hasEntry(victimPlayer.getName())
                && victimTeam.hasEntry(attackingPlayer.getName()));
        if (!sameTeam) return Decision.ABSTAIN;
        return attackerTeam.allowFriendlyFire() && victimTeam.allowFriendlyFire()
                ? Decision.ALLOW : Decision.DENY;
    }

    private Team entryTeam(Player player) {
        Team team = player.getScoreboard().getEntryTeam(player.getName());
        if (team != null) return team;
        return Bukkit.getScoreboardManager() == null ? null
                : Bukkit.getScoreboardManager().getMainScoreboard().getEntryTeam(player.getName());
    }

    static boolean blocksCombat(List<Decision> nativeDecisions, Decision scoreboardDecision) {
        boolean explicitlyAllowed = false;
        for (Decision decision : nativeDecisions) {
            if (decision == Decision.DENY) return true;
            if (decision == Decision.ALLOW) explicitlyAllowed = true;
        }
        return !explicitlyAllowed && scoreboardDecision == Decision.DENY;
    }

    enum Decision {
        ALLOW, DENY, ABSTAIN
    }

    private interface PolicyProvider {
        String name();

        Decision decide(OfflinePlayer attacker, OfflinePlayer victim);
    }

    @FunctionalInterface
    private interface ProviderFactory {
        PolicyProvider create(Plugin dependency) throws ReflectiveOperationException;
    }

    private abstract class ReflectiveProvider implements PolicyProvider {
        protected final Plugin dependency;
        private boolean failed;

        private ReflectiveProvider(Plugin dependency) {
            this.dependency = dependency;
        }

        @Override
        public final Decision decide(OfflinePlayer attacker, OfflinePlayer victim) {
            if (!dependency.isEnabled()) return Decision.ABSTAIN;
            if (failed) return Decision.DENY;
            try {
                return decideSafely(attacker, victim);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
                failed = true;
                integrationFailure(name(), dependency, unwrap(exception));
                return Decision.DENY;
            }
        }

        protected abstract Decision decideSafely(OfflinePlayer attacker, OfflinePlayer victim)
                throws ReflectiveOperationException;
    }

    private static final class FailedProvider implements PolicyProvider {
        private final String name;
        private final Plugin dependency;

        private FailedProvider(String name, Plugin dependency) {
            this.name = name;
            this.dependency = dependency;
        }

        @Override
        public String name() {
            return name + " (korumalı hata modu)";
        }

        @Override
        public Decision decide(OfflinePlayer attacker, OfflinePlayer victim) {
            return dependency.isEnabled() ? Decision.DENY : Decision.ABSTAIN;
        }
    }

    private final class BetterTeamsProvider extends ReflectiveProvider {
        private final Method getTeamManager;
        private final Method getLoadedTeams;
        private final Method getTeamPlayer;
        private final Method getId;
        private final Method isAlly;
        private final Method canDamage;
        private final Map<UUID, CachedTeam> teamCache = new HashMap<>();

        private BetterTeamsProvider(Plugin dependency) throws ReflectiveOperationException {
            super(dependency);
            ClassLoader loader = dependency.getClass().getClassLoader();
            Class<?> teamClass = Class.forName("com.booksaw.betterTeams.Team", false, loader);
            Class<?> teamManagerClass = Class.forName("com.booksaw.betterTeams.team.TeamManager", false, loader);
            getTeamManager = teamClass.getMethod("getTeamManager");
            getLoadedTeams = teamManagerClass.getMethod("getLoadedTeamListClone");
            getTeamPlayer = teamClass.getMethod("getTeamPlayer", OfflinePlayer.class);
            getId = teamClass.getMethod("getID");
            isAlly = teamClass.getMethod("isAlly", UUID.class);
            canDamage = teamClass.getMethod("canDamage", teamClass);
        }

        @Override
        public String name() {
            return "BetterTeams";
        }

        @Override
        protected Decision decideSafely(OfflinePlayer attacker, OfflinePlayer victim)
                throws ReflectiveOperationException {
            Object manager = getTeamManager.invoke(null);
            long now = System.nanoTime();
            CachedTeam attackerCached = teamCache.get(attacker.getUniqueId());
            CachedTeam victimCached = teamCache.get(victim.getUniqueId());
            Map<?, ?> loadedTeams = null;
            if (expired(attackerCached, now) || expired(victimCached, now)) {
                loadedTeams = (Map<?, ?>) getLoadedTeams.invoke(manager);
            }
            if (expired(attackerCached, now)) attackerCached = cacheTeam(attacker, loadedTeams, now);
            if (expired(victimCached, now)) victimCached = cacheTeam(victim, loadedTeams, now);
            Object attackerTeam = attackerCached.team;
            Object victimTeam = victimCached.team;
            if (attackerTeam == null || victimTeam == null) return Decision.ABSTAIN;
            UUID attackerId = (UUID) getId.invoke(attackerTeam);
            UUID victimId = (UUID) getId.invoke(victimTeam);
            boolean related = attackerId.equals(victimId)
                    || (boolean) isAlly.invoke(attackerTeam, victimId)
                    || (boolean) isAlly.invoke(victimTeam, attackerId);
            if (!related) return Decision.ABSTAIN;
            return (boolean) canDamage.invoke(attackerTeam, victimTeam) ? Decision.ALLOW : Decision.DENY;
        }

        private CachedTeam cacheTeam(OfflinePlayer player, Map<?, ?> loadedTeams, long now)
                throws ReflectiveOperationException {
            Object found = null;
            for (Object team : loadedTeams.values()) {
                if (getTeamPlayer.invoke(team, player) != null) {
                    found = team;
                    break;
                }
            }
            if (teamCache.size() >= 4096) teamCache.clear();
            CachedTeam cached = new CachedTeam(found, now + 1_000_000_000L);
            teamCache.put(player.getUniqueId(), cached);
            return cached;
        }

        private boolean expired(CachedTeam cached, long now) {
            return cached == null || now >= cached.expiresAtNanos;
        }

        private final class CachedTeam {
            private final Object team;
            private final long expiresAtNanos;

            private CachedTeam(Object team, long expiresAtNanos) {
                this.team = team;
                this.expiresAtNanos = expiresAtNanos;
            }
        }
    }

    private final class SimpleClansProvider extends ReflectiveProvider {
        private final Method getInstance;
        private final Method getClanManager;
        private final Method getSettingsManager;
        private final Method getClanPlayer;
        private final Method getClan;
        private final Method playerFriendlyFire;
        private final Method clanFriendlyFire;
        private final Method clanTag;
        private final Method isAlly;
        private final Method settingEnabled;
        private final Object globalFriendlyFire;

        @SuppressWarnings({"unchecked", "rawtypes"})
        private SimpleClansProvider(Plugin dependency) throws ReflectiveOperationException {
            super(dependency);
            ClassLoader loader = dependency.getClass().getClassLoader();
            Class<?> mainClass = Class.forName("net.sacredlabyrinth.phaed.simpleclans.SimpleClans", false, loader);
            Class<?> clanManagerClass = Class.forName(
                    "net.sacredlabyrinth.phaed.simpleclans.managers.ClanManager", false, loader);
            Class<?> clanPlayerClass = Class.forName(
                    "net.sacredlabyrinth.phaed.simpleclans.ClanPlayer", false, loader);
            Class<?> clanClass = Class.forName("net.sacredlabyrinth.phaed.simpleclans.Clan", false, loader);
            Class<?> settingsClass = Class.forName(
                    "net.sacredlabyrinth.phaed.simpleclans.managers.SettingsManager", false, loader);
            Class<?> configFieldClass = Class.forName(
                    "net.sacredlabyrinth.phaed.simpleclans.managers.SettingsManager$ConfigField", false, loader);

            getInstance = mainClass.getMethod("getInstance");
            getClanManager = mainClass.getMethod("getClanManager");
            getSettingsManager = mainClass.getMethod("getSettingsManager");
            getClanPlayer = clanManagerClass.getMethod("getClanPlayer", UUID.class);
            getClan = clanPlayerClass.getMethod("getClan");
            playerFriendlyFire = clanPlayerClass.getMethod("isFriendlyFire");
            clanFriendlyFire = clanClass.getMethod("isFriendlyFire");
            clanTag = clanClass.getMethod("getTag");
            isAlly = clanClass.getMethod("isAlly", String.class);
            settingEnabled = settingsClass.getMethod("is", configFieldClass);
            globalFriendlyFire = Enum.valueOf((Class<? extends Enum>) configFieldClass.asSubclass(Enum.class),
                    "GLOBAL_FRIENDLY_FIRE");
        }

        @Override
        public String name() {
            return "SimpleClans";
        }

        @Override
        protected Decision decideSafely(OfflinePlayer attacker, OfflinePlayer victim)
                throws ReflectiveOperationException {
            Object instance = getInstance.invoke(null);
            Object clanManager = getClanManager.invoke(instance);
            Object attackerPlayer = getClanPlayer.invoke(clanManager, attacker.getUniqueId());
            Object victimPlayer = getClanPlayer.invoke(clanManager, victim.getUniqueId());
            if (attackerPlayer == null || victimPlayer == null) return Decision.ABSTAIN;
            Object attackerClan = getClan.invoke(attackerPlayer);
            Object victimClan = getClan.invoke(victimPlayer);
            if (attackerClan == null || victimClan == null) return Decision.ABSTAIN;

            String attackerTag = (String) clanTag.invoke(attackerClan);
            boolean related = attackerClan.equals(victimClan) || (boolean) isAlly.invoke(victimClan, attackerTag);
            if (!related) return Decision.ABSTAIN;

            Object settingsManager = getSettingsManager.invoke(instance);
            boolean friendlyFire = (boolean) playerFriendlyFire.invoke(victimPlayer)
                    || (boolean) clanFriendlyFire.invoke(victimClan)
                    || (boolean) settingEnabled.invoke(settingsManager, globalFriendlyFire);
            return friendlyFire ? Decision.ALLOW : Decision.DENY;
        }
    }

    private final class TownyProvider extends ReflectiveProvider {
        private final Method getTownyInstance;
        private final Method getTownyWorld;
        private final Method isUsingTowny;
        private final Method isFriendlyFireEnabled;
        private final Method isAlly;

        private TownyProvider(Plugin dependency) throws ReflectiveOperationException {
            super(dependency);
            ClassLoader loader = dependency.getClass().getClassLoader();
            Class<?> townyApi = Class.forName("com.palmergames.bukkit.towny.TownyAPI", false, loader);
            Class<?> townyWorld = Class.forName("com.palmergames.bukkit.towny.object.TownyWorld", false, loader);
            Class<?> combatUtil = Class.forName("com.palmergames.bukkit.towny.utils.CombatUtil", false, loader);
            getTownyInstance = townyApi.getMethod("getInstance");
            getTownyWorld = townyApi.getMethod("getTownyWorld", org.bukkit.World.class);
            isUsingTowny = townyWorld.getMethod("isUsingTowny");
            isFriendlyFireEnabled = townyWorld.getMethod("isFriendlyFireEnabled");
            isAlly = combatUtil.getMethod("isAlly", String.class, String.class);
        }

        @Override
        public String name() {
            return "Towny";
        }

        @Override
        protected Decision decideSafely(OfflinePlayer attacker, OfflinePlayer victim)
                throws ReflectiveOperationException {
            Player attackingPlayer = attacker.getPlayer();
            Player victimPlayer = victim.getPlayer();
            if (attackingPlayer == null || victimPlayer == null) return Decision.ABSTAIN;
            boolean allied = (boolean) isAlly.invoke(null, attackingPlayer.getName(), victimPlayer.getName());
            if (!allied) return Decision.ABSTAIN;
            Object towny = getTownyInstance.invoke(null);
            Object world = getTownyWorld.invoke(towny, victimPlayer.getWorld());
            if (world == null || !(boolean) isUsingTowny.invoke(world)) return Decision.ABSTAIN;
            return (boolean) isFriendlyFireEnabled.invoke(world) ? Decision.ALLOW : Decision.DENY;
        }
    }

    private void integrationFailure(String integration, Plugin dependency, Throwable exception) {
        plugin.getDiagnostics().errorRateLimited("team-integration-" + integration, WARNING_INTERVAL_MILLIS,
                "TEAM_INTEGRATION_API_FAILURE",
                integration + " takım/klan PvP API denetimi hata verdi; köpek-oyuncu savaşı korumalı olarak engellendi ve reload sonrası yeniden denenecek.",
                Map.of("integration", integration, "version", dependency.getPluginMeta().getVersion(),
                        "exceptionType", exception.getClass().getName(),
                        "exceptionMessage", String.valueOf(exception.getMessage())), exception);
    }

    private static Throwable unwrap(Throwable throwable) {
        if (throwable instanceof InvocationTargetException invocation && invocation.getCause() != null) {
            return invocation.getCause();
        }
        return throwable;
    }
}
