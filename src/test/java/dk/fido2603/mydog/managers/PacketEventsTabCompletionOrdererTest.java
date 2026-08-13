package dk.fido2603.mydog.managers;

import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTabComplete;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PacketEventsTabCompletionOrdererTest {
    @Test
    void movesAllSelectorAheadOfNumericIdentifiers() {
        List<WrapperPlayServerTabComplete.CommandMatch> matches = List.of(
                match("1"), match("12"), match("2"), match("tümü"));

        List<String> ordered = PacketEventsTabCompletionOrderer.prioritizeAll(matches).stream()
                .map(WrapperPlayServerTabComplete.CommandMatch::getText)
                .toList();

        assertEquals(List.of("tümü", "1", "12", "2"), ordered);
    }

    @Test
    void preservesResponsesWithoutAllSelector() {
        List<WrapperPlayServerTabComplete.CommandMatch> matches = List.of(match("1"), match("2"));

        assertEquals(matches, PacketEventsTabCompletionOrderer.prioritizeAll(matches));
    }

    private static WrapperPlayServerTabComplete.CommandMatch match(String text) {
        return new WrapperPlayServerTabComplete.CommandMatch(text);
    }
}
