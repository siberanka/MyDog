package dk.fido2603.mydog.managers;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.SimpleCommandMap;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandManagerTest {
    @Test
    void unregisterRemovesPrimaryAliasAndNamespaceMappings() {
        SimpleCommandMap commandMap = new SimpleCommandMap(null, new HashMap<>());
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
}
