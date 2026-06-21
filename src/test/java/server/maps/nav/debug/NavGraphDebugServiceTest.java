package server.maps.nav.debug;

import client.Character;
import client.Client;
import net.packet.Packet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import server.maps.nav.NavGraph;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NavGraphDebugServiceTest {
    private static final int MAP_ID = 104040000;

    @Mock
    private Client client;
    @Mock
    private Character player;

    private NavGraphDebugState state;

    @BeforeEach
    void setUp() {
        state = new NavGraphDebugState();
        when(client.getPlayer()).thenReturn(player);
        when(client.getNavGraphDebugState()).thenReturn(state);
        when(client.isSessionActive()).thenReturn(true);
        when(player.gmLevel()).thenReturn(5);
        when(player.getMapId()).thenReturn(MAP_ID);
        lenient().when(player.getName()).thenReturn("TestGM");
    }

    @Test
    void enableSendsPacketsOnlyToRequestingClientAndCompletesPendingState() {
        NavGraphDebugService service = service(ignored -> emptyGraph(), ignored -> Optional.empty(), Runnable::run);

        service.enable(client);

        ArgumentCaptor<Packet> packets = ArgumentCaptor.forClass(Packet.class);
        verify(client, org.mockito.Mockito.times(2)).sendPacket(packets.capture());
        assertEquals(List.of(NavGraphDebugPackets.BEGIN, NavGraphDebugPackets.COMMIT),
                packets.getAllValues().stream().map(packet -> Byte.toUnsignedInt(packet.getBytes()[3])).toList());
        assertTrue(state.snapshot().enabled());
        assertFalse(state.snapshot().pending());
    }

    @Test
    void reloadUsesOnlyCacheLookup() {
        AtomicInteger loads = new AtomicInteger();
        AtomicInteger cacheReads = new AtomicInteger();
        NavGraphDebugService service = service(
                ignored -> {
                    loads.incrementAndGet();
                    return emptyGraph();
                },
                ignored -> {
                    cacheReads.incrementAndGet();
                    return Optional.of(emptyGraph());
                },
                Runnable::run);
        state.enableAndBeginTransfer(MAP_ID);

        service.reload(client);

        assertEquals(0, loads.get());
        assertEquals(1, cacheReads.get());
        verify(client, org.mockito.Mockito.times(2)).sendPacket(any(Packet.class));
    }

    @Test
    void staleMapResultIsNotSent() {
        QueuedExecutor executor = new QueuedExecutor();
        NavGraphDebugService service = service(ignored -> emptyGraph(), ignored -> Optional.empty(), executor);
        service.enable(client);
        when(player.getMapId()).thenReturn(MAP_ID + 1);

        executor.runAll();

        verify(client, never()).sendPacket(any(Packet.class));
    }

    @Test
    void mapTransitionSchedulesOnlyWhenEnabled() {
        AtomicInteger loads = new AtomicInteger();
        NavGraphDebugService service = service(ignored -> {
            loads.incrementAndGet();
            return emptyGraph();
        }, ignored -> Optional.empty(), Runnable::run);

        service.onMapTransition(client);
        assertEquals(0, loads.get());

        state.enableAndBeginTransfer(MAP_ID);
        service.onMapTransition(client);
        assertEquals(1, loads.get());
    }

    private static NavGraphDebugService service(
            java.util.function.IntFunction<NavGraph> loader,
            java.util.function.Function<Integer, Optional<NavGraph>> cache,
            Executor executor) {
        return new NavGraphDebugService(loader, cache, executor);
    }

    private static NavGraph emptyGraph() {
        return new NavGraph(List.of(), List.of());
    }

    private static final class QueuedExecutor implements Executor {
        private final List<Runnable> tasks = new ArrayList<>();

        @Override
        public void execute(Runnable command) {
            tasks.add(command);
        }

        void runAll() {
            List.copyOf(tasks).forEach(Runnable::run);
            tasks.clear();
        }
    }
}
