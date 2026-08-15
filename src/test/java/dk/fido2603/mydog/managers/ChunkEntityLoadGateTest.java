package dk.fido2603.mydog.managers;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ChunkEntityLoadGateTest {
    @Test
    void waitsForEntityWhenChunkFutureCompletesFirst() {
        ChunkEntityLoadGate gate = new ChunkEntityLoadGate();

        assertEquals(ChunkEntityLoadGate.Outcome.WAITING, gate.chunkReady());
        assertEquals(ChunkEntityLoadGate.Outcome.READY, gate.entityReady());
    }

    @Test
    void waitsForChunkWhenEntitiesLoadEventArrivesFirst() {
        ChunkEntityLoadGate gate = new ChunkEntityLoadGate();

        assertEquals(ChunkEntityLoadGate.Outcome.WAITING, gate.entityReady());
        assertEquals(ChunkEntityLoadGate.Outcome.READY, gate.chunkReady());
    }

    @Test
    void timeoutAndCancellationAreTerminal() {
        ChunkEntityLoadGate timedOut = new ChunkEntityLoadGate();
        assertEquals(ChunkEntityLoadGate.Outcome.TIMED_OUT, timedOut.timeout());
        assertEquals(ChunkEntityLoadGate.Outcome.TIMED_OUT, timedOut.entityReady());
        assertEquals(ChunkEntityLoadGate.Outcome.TIMED_OUT, timedOut.chunkReady());

        ChunkEntityLoadGate cancelled = new ChunkEntityLoadGate();
        assertEquals(ChunkEntityLoadGate.Outcome.CANCELLED, cancelled.cancel());
        assertEquals(ChunkEntityLoadGate.Outcome.CANCELLED, cancelled.entityReady());
        assertEquals(ChunkEntityLoadGate.Outcome.CANCELLED, cancelled.chunkReady());
    }
}
