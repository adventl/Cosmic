package server.maps.nav.debug;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NavGraphDebugStateTest {
    @Test
    void enableDisableAndRepeatedEnableInvalidateOlderTransfers() {
        NavGraphDebugState state = new NavGraphDebugState();

        int first = state.enableAndBeginTransfer(100);
        int second = state.enableAndBeginTransfer(100);

        assertNotEquals(first, second);
        assertFalse(state.isCurrent(100, first));
        assertTrue(state.isCurrent(100, second));

        state.disable();
        assertFalse(state.snapshot().enabled());
        assertFalse(state.snapshot().pending());
        assertFalse(state.isCurrent(100, second));
    }

    @Test
    void mapChangeInvalidatesPendingOldMap() {
        NavGraphDebugState state = new NavGraphDebugState();
        int oldTransfer = state.enableAndBeginTransfer(100);
        int newTransfer = state.beginTransferIfEnabled(200).orElseThrow();

        assertFalse(state.isCurrent(100, oldTransfer));
        assertTrue(state.isCurrent(200, newTransfer));
        assertTrue(state.completeIfCurrent(200, newTransfer));
        assertFalse(state.snapshot().pending());
        assertTrue(state.snapshot().enabled());
    }
}
