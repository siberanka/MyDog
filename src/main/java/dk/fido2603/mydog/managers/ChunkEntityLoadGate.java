package dk.fido2603.mydog.managers;

/**
 * Coordinates the two independent parts of an asynchronous chunk load. Paper may complete the
 * chunk future before or after the chunk's entities are exposed through {@code EntitiesLoadEvent}.
 */
final class ChunkEntityLoadGate {
    enum Outcome {
        WAITING,
        READY,
        TIMED_OUT,
        CANCELLED
    }

    private boolean chunkReady;
    private boolean entityReady;
    private Outcome terminalOutcome;

    Outcome chunkReady() {
        if (terminalOutcome != null) return terminalOutcome;
        chunkReady = true;
        return readyIfComplete();
    }

    Outcome entityReady() {
        if (terminalOutcome != null) return terminalOutcome;
        entityReady = true;
        return readyIfComplete();
    }

    Outcome timeout() {
        if (terminalOutcome != null) return terminalOutcome;
        terminalOutcome = Outcome.TIMED_OUT;
        return terminalOutcome;
    }

    Outcome cancel() {
        if (terminalOutcome != null) return terminalOutcome;
        terminalOutcome = Outcome.CANCELLED;
        return terminalOutcome;
    }

    boolean isTerminal() {
        return terminalOutcome != null;
    }

    private Outcome readyIfComplete() {
        if (!chunkReady || !entityReady) return Outcome.WAITING;
        terminalOutcome = Outcome.READY;
        return terminalOutcome;
    }
}
