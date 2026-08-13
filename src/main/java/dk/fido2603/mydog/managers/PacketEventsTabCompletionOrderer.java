package dk.fido2603.mydog.managers;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientTabComplete;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTabComplete;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/** Restores plugin-defined ordering after Brigadier alphabetically rebuilds legacy suggestions. */
final class PacketEventsTabCompletionOrderer extends PacketListenerAbstract implements AutoCloseable {
    private final Predicate<String> requestMatcher;
    private final Map<UUID, Integer> pendingTransactions = new ConcurrentHashMap<>();

    PacketEventsTabCompletionOrderer(Predicate<String> requestMatcher) {
        super(PacketListenerPriority.HIGHEST);
        this.requestMatcher = requestMatcher;
        var api = PacketEvents.getAPI();
        if (api == null || !api.isLoaded() || !api.isInitialized() || api.isTerminated()) {
            throw new IllegalStateException("PacketEvents API hazır değil");
        }
        api.getEventManager().registerListener(this);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() != PacketType.Play.Client.TAB_COMPLETE) return;
        UUID playerId = event.getUser().getUUID();
        WrapperPlayClientTabComplete request = new WrapperPlayClientTabComplete(event);
        if (!requestMatcher.test(request.getText())) {
            pendingTransactions.remove(playerId);
            return;
        }
        request.getTransactionId().ifPresentOrElse(
                transaction -> pendingTransactions.put(playerId, transaction),
                () -> pendingTransactions.remove(playerId));
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (event.getPacketType() != PacketType.Play.Server.TAB_COMPLETE) return;
        WrapperPlayServerTabComplete response = new WrapperPlayServerTabComplete(event);
        Integer transaction = response.getTransactionId().orElse(null);
        if (transaction == null || !pendingTransactions.remove(event.getUser().getUUID(), transaction)) return;

        List<WrapperPlayServerTabComplete.CommandMatch> ordered = prioritizeAll(response.getCommandMatches());
        response.setCommandMatches(ordered);
        event.markForReEncode(true);
    }

    static List<WrapperPlayServerTabComplete.CommandMatch> prioritizeAll(
            List<WrapperPlayServerTabComplete.CommandMatch> matches) {
        int allIndex = -1;
        for (int index = 0; index < matches.size(); index++) {
            if ("tümü".equals(matches.get(index).getText())) {
                allIndex = index;
                break;
            }
        }
        if (allIndex <= 0) return matches;
        List<WrapperPlayServerTabComplete.CommandMatch> ordered = new ArrayList<>(matches.size());
        ordered.add(matches.get(allIndex));
        for (int index = 0; index < matches.size(); index++) {
            if (index != allIndex) ordered.add(matches.get(index));
        }
        return ordered;
    }

    @Override
    public void close() {
        pendingTransactions.clear();
        var api = PacketEvents.getAPI();
        if (api != null && !api.isTerminated()) api.getEventManager().unregisterListener(this);
    }
}
