package server.maps.nav.debug;

import client.Character;
import client.Client;
import net.packet.Packet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import server.maps.nav.NavGraph;
import server.maps.nav.NavigationManager;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.IntFunction;

public final class NavGraphDebugService {
    private static final Logger log = LoggerFactory.getLogger(NavGraphDebugService.class);
    private static final int REQUIRED_GM_LEVEL = 5;
    private static final AtomicInteger THREAD_SEQUENCE = new AtomicInteger();

    private static final NavGraphDebugService INSTANCE = runtimeService();

    private final IntFunction<NavGraph> graphLoader;
    private final Function<Integer, Optional<NavGraph>> cacheLookup;
    private final Executor executor;

    NavGraphDebugService(
            IntFunction<NavGraph> graphLoader,
            Function<Integer, Optional<NavGraph>> cacheLookup,
            Executor executor) {
        this.graphLoader = graphLoader;
        this.cacheLookup = cacheLookup;
        this.executor = executor;
    }

    public static NavGraphDebugService getInstance() {
        return INSTANCE;
    }

    public void enable(Client client) {
        Character player = authorizedPlayer(client);
        if (player == null) {
            return;
        }
        int mapId = player.getMapId();
        int transferId = client.getNavGraphDebugState().enableAndBeginTransfer(mapId);
        log.info("Enabled nav graph debug overlay for {} on map {}", player.getName(), mapId);
        schedule(client, mapId, transferId, false);
    }

    public void disable(Client client) {
        Character player = authorizedPlayer(client);
        if (player == null) {
            return;
        }
        int mapId = player.getMapId();
        int transferId = client.getNavGraphDebugState().disable();
        client.sendPacket(NavGraphDebugPackets.clear(transferId, mapId));
        log.info("Disabled nav graph debug overlay for {} on map {}", player.getName(), mapId);
    }

    public void status(Client client) {
        Character player = authorizedPlayer(client);
        if (player == null) {
            return;
        }
        NavGraphDebugState.Snapshot state = client.getNavGraphDebugState().snapshot();
        String pending = state.pending() ? Integer.toString(state.pendingMapId()) : "none";
        player.yellowMessage("Nav debug: " + (state.enabled() ? "enabled" : "disabled")
                + ", map " + player.getMapId() + ", pending map " + pending + ".");
    }

    public void reload(Client client) {
        Character player = authorizedPlayer(client);
        if (player == null) {
            return;
        }
        int mapId = player.getMapId();
        OptionalInt transferId = client.getNavGraphDebugState().beginTransferIfEnabled(mapId);
        if (transferId.isEmpty()) {
            player.yellowMessage("Nav debug is disabled. Use !navdebug on first.");
            return;
        }
        schedule(client, mapId, transferId.getAsInt(), true);
    }

    public void onMapTransition(Client client) {
        Character player = client.getPlayer();
        if (player == null || player.gmLevel() < REQUIRED_GM_LEVEL) {
            return;
        }
        int mapId = player.getMapId();
        OptionalInt transferId = client.getNavGraphDebugState().beginTransferIfEnabled(mapId);
        if (transferId.isPresent()) {
            schedule(client, mapId, transferId.getAsInt(), false);
        }
    }

    private void schedule(Client client, int mapId, int transferId, boolean cachedOnly) {
        WeakReference<Client> clientReference = new WeakReference<>(client);
        try {
            executor.execute(() -> prepareAndSend(clientReference, mapId, transferId, cachedOnly));
        } catch (RejectedExecutionException exception) {
            client.getNavGraphDebugState().completeIfCurrent(mapId, transferId);
            message(client, "Nav debug is busy; try again shortly.");
            log.warn("Rejected nav graph debug transfer for map {}", mapId);
        }
    }

    private void prepareAndSend(
            WeakReference<Client> clientReference, int mapId, int transferId, boolean cachedOnly) {
        try {
            Optional<NavGraph> graph = cachedOnly ? cacheLookup.apply(mapId) : Optional.of(graphLoader.apply(mapId));
            if (graph.isEmpty()) {
                completeAndMessage(clientReference, mapId, transferId,
                        "No in-memory nav graph exists for map " + mapId + ".");
                return;
            }

            List<Packet> packets = NavGraphDebugPackets.transfer(transferId, mapId, graph.get());
            Client client = clientReference.get();
            if (!isCurrent(client, mapId, transferId)) {
                return;
            }

            int byteCount = 0;
            client.lockClient();
            try {
                if (!isCurrent(client, mapId, transferId)) {
                    return;
                }
                for (Packet packet : packets) {
                    byteCount += packet.getBytes().length;
                    client.sendPacket(packet);
                }
            } finally {
                client.unlockClient();
            }
            if (client.getNavGraphDebugState().completeIfCurrent(mapId, transferId)) {
                log.info(
                        "Sent nav graph debug transfer {} for map {} ({} nodes, {} edges, {} packets, {} bytes)",
                        transferId,
                        mapId,
                        graph.get().nodes().size(),
                        graph.get().edges().size(),
                        packets.size(),
                        byteCount);
            }
        } catch (RuntimeException exception) {
            completeAndMessage(clientReference, mapId, transferId,
                    "Failed to prepare nav graph for map " + mapId + ": " + rootMessage(exception));
            log.warn("Failed nav graph debug transfer {} for map {}", transferId, mapId, exception);
        }
    }

    private void completeAndMessage(
            WeakReference<Client> clientReference, int mapId, int transferId, String text) {
        Client client = clientReference.get();
        if (client != null && client.getNavGraphDebugState().completeIfCurrent(mapId, transferId)) {
            message(client, text);
        }
    }

    private boolean isCurrent(Client client, int mapId, int transferId) {
        if (client == null || !client.isSessionActive()) {
            return false;
        }
        Character player = client.getPlayer();
        return player != null
                && player.gmLevel() >= REQUIRED_GM_LEVEL
                && player.getMapId() == mapId
                && client.getNavGraphDebugState().isCurrent(mapId, transferId);
    }

    private Character authorizedPlayer(Client client) {
        Character player = client.getPlayer();
        if (player == null || player.gmLevel() < REQUIRED_GM_LEVEL) {
            if (player != null) {
                player.yellowMessage("Nav debug requires GM level 5.");
            }
            return null;
        }
        return player;
    }

    private void message(Client client, String text) {
        Character player = client.getPlayer();
        if (player != null) {
            player.yellowMessage(text);
        }
    }

    private static String rootMessage(RuntimeException exception) {
        Throwable cause = exception;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
    }

    private static NavGraphDebugService runtimeService() {
        NavigationManager manager = NavigationManager.getInstance();
        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                1,
                2,
                30,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(32),
                runnable -> {
                    Thread thread = new Thread(runnable, "nav-graph-debug-" + THREAD_SEQUENCE.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy());
        executor.allowCoreThreadTimeOut(true);
        return new NavGraphDebugService(manager::getGraph, manager::getCachedGraph, executor);
    }
}
