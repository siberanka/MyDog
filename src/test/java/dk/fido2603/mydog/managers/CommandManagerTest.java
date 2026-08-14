package dk.fido2603.mydog.managers;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.SimpleCommandMap;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.AbstractMap;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandManagerTest {
    @Test
    void unregisterRemovesPrimaryAliasAndNamespaceMappings() {
        SimpleCommandMap commandMap = new SimpleCommandMap(null, new NoIteratorRemovalMap<>());
        Command command = new Command("evcil", "", "/evcil", List.of("dost")) {
            @Override
            public boolean execute(CommandSender sender, String commandLabel, String[] args) {
                return true;
            }
        };

        commandMap.register("köpek", command);
        assertTrue(commandMap.getKnownCommands().containsValue(command));

        CommandManager.unregisterCommand(commandMap, command);

        assertFalse(commandMap.getKnownCommands().containsValue(command));
    }

    @Test
    void freeCommandSupportsAllSelector() {
        assertTrue(CommandManager.supportsAll(CommandSettings.Action.FREE));
        assertTrue(CommandManager.supportsAll(CommandSettings.Action.CALM));
        assertFalse(CommandManager.supportsAll(CommandSettings.Action.RENAME));
    }

    @Test
    void recognizesOnlyMyDogAllSelectorRequests() {
        CommandSettings settings = CommandSettings.defaultsOnly();

        assertTrue(CommandManager.isAllSelectorCompletionRequest("/köpek uyut ", settings));
        assertTrue(CommandManager.isAllSelectorCompletionRequest("/mydog:köpek özgür 1", settings));
        assertFalse(CommandManager.isAllSelectorCompletionRequest("/köpek adlandır ", settings));
        assertFalse(CommandManager.isAllSelectorCompletionRequest("/başka uyut ", settings));
        assertFalse(CommandManager.isAllSelectorCompletionRequest("/köpek uyut 1 fazla", settings));
    }

    @Test
    void allDogSelectorSuggestionsKeepTheIdentifierExecutableAndShowTheCurrentName() {
        assertEquals("12:Kara_Baş", CommandManager.dogSuggestion(12, "Kara Baş"));
        assertEquals(12, CommandManager.dogIdentifier("12:Kara_Baş"));
        assertEquals(12, CommandManager.dogIdentifier("12"));
        assertNull(CommandManager.dogIdentifier("12:"));
        assertNull(CommandManager.dogIdentifier(":Kara"));

        for (CommandSettings.Action action : List.of(
                CommandSettings.Action.STATS, CommandSettings.Action.HEAL, CommandSettings.Action.COME_HERE,
                CommandSettings.Action.SIT, CommandSettings.Action.STAND, CommandSettings.Action.ATTACK,
                CommandSettings.Action.DEFENCE, CommandSettings.Action.CALM, CommandSettings.Action.RENAME, CommandSettings.Action.SET_ID,
                CommandSettings.Action.PUT_DOWN, CommandSettings.Action.FREE, CommandSettings.Action.SET_LEVEL,
                CommandSettings.Action.TRADE)) {
            assertTrue(CommandManager.usesDogSelector(action), action.name());
        }
        assertFalse(CommandManager.usesDogSelector(CommandSettings.Action.HELP));
    }

    /** Mirrors Paper 26.x: key-based removal works, but entrySet iterator removal does not. */
    private static final class NoIteratorRemovalMap<K, V> extends AbstractMap<K, V> {
        private final Map<K, V> values = new HashMap<>();

        @Override
        public V put(K key, V value) {
            return values.put(key, value);
        }

        @Override
        public V get(Object key) {
            return values.get(key);
        }

        @Override
        public boolean remove(Object key, Object value) {
            return values.remove(key, value);
        }

        @Override
        public Set<Entry<K, V>> entrySet() {
            return Collections.unmodifiableMap(values).entrySet();
        }
    }
}
