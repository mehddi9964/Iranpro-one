package ir.pro.iranpro;

/**
 * Serializes connection lifecycle transitions and rejects stale asynchronous work.
 * The VPN service remains the owner of libbox; this class only coordinates lifecycle state.
 */
final class ConnectionStateMachine {
    enum State { IDLE, CONNECTING, TUNNEL, CONNECTED, STOPPING, ERROR }

    private State state = State.IDLE;
    private long generation = 0L;

    synchronized long beginConnect() {
        if (state != State.IDLE && state != State.ERROR) return -1L;
        generation++;
        state = State.CONNECTING;
        return generation;
    }

    synchronized long beginStop() {
        if (state == State.IDLE || state == State.STOPPING) return -1L;
        generation++;
        state = State.STOPPING;
        return generation;
    }

    synchronized boolean transition(long token, State next) {
        if (token != generation || next == null) return false;
        boolean allowed;
        switch (state) {
            case CONNECTING:
                allowed = next == State.TUNNEL || next == State.ERROR || next == State.STOPPING;
                break;
            case TUNNEL:
                allowed = next == State.CONNECTED || next == State.ERROR || next == State.STOPPING || next == State.TUNNEL;
                break;
            case CONNECTED:
                allowed = next == State.TUNNEL || next == State.ERROR || next == State.STOPPING || next == State.CONNECTED;
                break;
            case STOPPING:
                allowed = next == State.IDLE || next == State.ERROR;
                break;
            case ERROR:
            case IDLE:
            default:
                allowed = false;
        }
        if (!allowed) return false;
        state = next;
        return true;
    }

    synchronized boolean isCurrent(long token) {
        return token == generation;
    }

    synchronized boolean isActive() {
        return state == State.CONNECTING || state == State.TUNNEL || state == State.CONNECTED || state == State.STOPPING;
    }

    synchronized State state() { return state; }
    synchronized long generation() { return generation; }

    synchronized void invalidate() {
        generation++;
        state = State.IDLE;
    }
}
