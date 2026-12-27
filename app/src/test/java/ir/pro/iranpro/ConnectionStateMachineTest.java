package ir.pro.iranpro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ConnectionStateMachineTest {
    @Test public void connectTunnelConnectedAndStopLifecycle() {
        ConnectionStateMachine machine = new ConnectionStateMachine();
        long connect = machine.beginConnect();
        assertTrue(connect > 0);
        assertEquals(ConnectionStateMachine.State.CONNECTING, machine.state());
        assertTrue(machine.transition(connect, ConnectionStateMachine.State.TUNNEL));
        assertTrue(machine.transition(connect, ConnectionStateMachine.State.CONNECTED));
        long stop = machine.beginStop();
        assertTrue(stop > connect);
        assertFalse(machine.transition(connect, ConnectionStateMachine.State.CONNECTED));
        assertTrue(machine.transition(stop, ConnectionStateMachine.State.IDLE));
        assertEquals(ConnectionStateMachine.State.IDLE, machine.state());
    }

    @Test public void rejectsDuplicateConnectAndStop() {
        ConnectionStateMachine machine = new ConnectionStateMachine();
        long first = machine.beginConnect();
        assertEquals(-1L, machine.beginConnect());
        assertTrue(machine.transition(first, ConnectionStateMachine.State.TUNNEL));
        long stop = machine.beginStop();
        assertEquals(-1L, machine.beginStop());
        assertTrue(machine.transition(stop, ConnectionStateMachine.State.IDLE));
    }

    @Test public void permitsRetryAfterFailure() {
        ConnectionStateMachine machine = new ConnectionStateMachine();
        long first = machine.beginConnect();
        assertTrue(machine.transition(first, ConnectionStateMachine.State.ERROR));
        long retry = machine.beginConnect();
        assertTrue(retry > first);
        assertFalse(machine.transition(first, ConnectionStateMachine.State.CONNECTED));
    }

    @Test public void rejectsInvalidTransitions() {
        ConnectionStateMachine machine = new ConnectionStateMachine();
        long first = machine.beginConnect();
        assertFalse(machine.transition(first, ConnectionStateMachine.State.CONNECTED));
        assertEquals(ConnectionStateMachine.State.CONNECTING, machine.state());
    }
}
