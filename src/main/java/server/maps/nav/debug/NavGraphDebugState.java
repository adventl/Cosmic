package server.maps.nav.debug;

import java.util.OptionalInt;

/** Connection-scoped state for the nav graph debug overlay. */
public final class NavGraphDebugState {
    public static final int NO_PENDING_MAP = -1;

    private boolean enabled;
    private int pendingMapId = NO_PENDING_MAP;
    private int latestTransferId;

    public synchronized int enableAndBeginTransfer(int mapId) {
        enabled = true;
        return beginTransferInternal(mapId);
    }

    public synchronized OptionalInt beginTransferIfEnabled(int mapId) {
        return enabled ? OptionalInt.of(beginTransferInternal(mapId)) : OptionalInt.empty();
    }

    public synchronized int disable() {
        enabled = false;
        pendingMapId = NO_PENDING_MAP;
        return ++latestTransferId;
    }

    public synchronized boolean isCurrent(int mapId, int transferId) {
        return enabled && pendingMapId == mapId && latestTransferId == transferId;
    }

    public synchronized boolean completeIfCurrent(int mapId, int transferId) {
        if (!isCurrent(mapId, transferId)) {
            return false;
        }
        pendingMapId = NO_PENDING_MAP;
        return true;
    }

    public synchronized Snapshot snapshot() {
        return new Snapshot(enabled, pendingMapId, latestTransferId);
    }

    private int beginTransferInternal(int mapId) {
        pendingMapId = mapId;
        return ++latestTransferId;
    }

    public record Snapshot(boolean enabled, int pendingMapId, int latestTransferId) {
        public boolean pending() {
            return pendingMapId != NO_PENDING_MAP;
        }
    }
}
