package server.maps.nav;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import server.maps.geometry.ClimbableSegment;
import server.maps.geometry.FootholdCluster;
import server.maps.geometry.FootholdSegment;
import server.maps.geometry.MapGeometry;
import server.maps.geometry.MapGeometryBounds;
import server.maps.geometry.MapGeometryParser;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NavigationManagerTest {
    private static final int MAP_ID = 104040000;

    @TempDir
    private Path tempDir;

    @Test
    void returnsInMemoryCachedGraphOnSecondCallWithoutRebuilding() {
        AtomicInteger parseCount = new AtomicInteger();
        AtomicInteger buildCount = new AtomicInteger();
        NavGraph graph = simpleGraph();
        NavigationManager manager = manager(parseCount, buildCount, ignored -> graph);

        NavGraph first = manager.getGraph(MAP_ID);
        NavGraph second = manager.getGraph(MAP_ID);

        assertSame(first, second);
        assertEquals(1, parseCount.get());
        assertEquals(1, buildCount.get());
    }

    @Test
    void cachedLookupNeverParsesOrBuilds() {
        AtomicInteger parseCount = new AtomicInteger();
        AtomicInteger buildCount = new AtomicInteger();
        NavigationManager manager = manager(parseCount, buildCount, ignored -> simpleGraph());

        assertTrue(manager.getCachedGraph(MAP_ID).isEmpty());
        assertEquals(0, parseCount.get());
        assertEquals(0, buildCount.get());

        NavGraph loaded = manager.getGraph(MAP_ID);
        assertSame(loaded, manager.getCachedGraph(MAP_ID).orElseThrow());
        assertEquals(1, parseCount.get());
        assertEquals(1, buildCount.get());
    }

    @Test
    void missingNavFileBuildsGraphAndWritesCacheFile() throws Exception {
        AtomicInteger parseCount = new AtomicInteger();
        AtomicInteger buildCount = new AtomicInteger();
        NavigationManager manager = manager(parseCount, buildCount, ignored -> simpleGraph());
        Path navFile = navFile();

        assertFalse(Files.exists(navFile));

        NavGraph graph = manager.getGraph(MAP_ID);

        assertFalse(graph.nodes().isEmpty());
        assertTrue(Files.exists(navFile));
        assertTrue(Files.exists(debugFile()));
        assertEquals(1, parseCount.get());
        assertEquals(1, buildCount.get());
    }

    @Test
    void clearedMemoryCacheLoadsExistingNavFileWithoutRebuilding() {
        AtomicInteger parseCount = new AtomicInteger();
        AtomicInteger buildCount = new AtomicInteger();
        NavigationManager manager = manager(parseCount, buildCount, ignored -> simpleGraph());

        NavGraph built = manager.getGraph(MAP_ID);
        manager.clearCache();
        NavGraph loaded = manager.getGraph(MAP_ID);

        assertNotSame(built, loaded);
        assertEquals(built.nodes().size(), loaded.nodes().size());
        assertEquals(built.edges().size(), loaded.edges().size());
        assertEquals(2, parseCount.get());
        assertEquals(1, buildCount.get());
    }

    @Test
    void corruptNavFileIsIgnoredAndRebuilt() throws Exception {
        Files.createDirectories(tempDir);
        Files.writeString(navFile(), "not a nav file");
        AtomicInteger buildCount = new AtomicInteger();
        NavigationManager manager = manager(new AtomicInteger(), buildCount, ignored -> simpleGraph());

        NavGraph graph = manager.getGraph(MAP_ID);

        assertFalse(graph.nodes().isEmpty());
        assertEquals(1, buildCount.get());
        WZNavV1Codec.NavFile rebuilt = new WZNavV1Codec().read(navFile());
        assertEquals(graph.nodes().size(), rebuilt.graph().nodes().size());
        assertEquals(graph.edges().size(), rebuilt.graph().edges().size());
    }

    @Test
    void concurrentRequestsForSameMapBuildOnlyOnce() throws Exception {
        AtomicInteger buildCount = new AtomicInteger();
        CountDownLatch buildEntered = new CountDownLatch(1);
        CountDownLatch releaseBuild = new CountDownLatch(1);
        NavGraph graph = simpleGraph();
        NavigationManager manager = new NavigationManager(
                tempDir,
                ignored -> geometry(MAP_ID, MAP_ID),
                (geometry, profile) -> {
                    buildCount.incrementAndGet();
                    buildEntered.countDown();
                    await(releaseBuild);
                    return graph;
                });

        ExecutorService executor = Executors.newFixedThreadPool(6);
        try {
            List<Future<NavGraph>> futures = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                futures.add(executor.submit(() -> manager.getGraph(MAP_ID)));
            }

            assertTrue(buildEntered.await(5, TimeUnit.SECONDS));
            releaseBuild.countDown();

            for (Future<NavGraph> future : futures) {
                assertSame(graph, future.get(5, TimeUnit.SECONDS));
            }
        } finally {
            executor.shutdownNow();
        }

        assertEquals(1, buildCount.get());
    }

    @Test
    void wzBackedSmokeBuildsAndLoadsHenesysGraphThroughTemporaryCacheRoot() {
        NavigationManager manager = new NavigationManager(
                tempDir,
                new MapGeometryParser()::parse,
                new MapNavGraphBuilder()::build);

        NavGraph built = manager.getGraph(MAP_ID);
        manager.clearCache();
        NavGraph loaded = manager.getGraph(MAP_ID);

        assertTrue(Files.exists(navFile()));
        assertFalse(built.nodes().isEmpty());
        assertEquals(built.nodes().size(), loaded.nodes().size());
        assertEquals(built.edges().size(), loaded.edges().size());
    }

    private NavigationManager manager(
            AtomicInteger parseCount,
            AtomicInteger buildCount,
            java.util.function.Function<MapGeometry, NavGraph> buildGraph) {
        return new NavigationManager(
                tempDir,
                mapId -> {
                    parseCount.incrementAndGet();
                    return geometry(mapId, mapId);
                },
                (geometry, profile) -> {
                    buildCount.incrementAndGet();
                    return buildGraph.apply(geometry);
                });
    }

    private static MapGeometry geometry(int requestedMapId, int sourceMapId) {
        List<FootholdSegment> footholds = List.of(new FootholdSegment(1, 0, 0, 0, 0, 100, 10, 0, 0));
        List<ClimbableSegment> climbables = List.of(new ClimbableSegment(1, 50, 0, 100, 1, 1, 0));
        return new MapGeometry(
                requestedMapId,
                sourceMapId,
                MapGeometryBounds.fromFootholds(footholds),
                footholds,
                climbables,
                FootholdCluster.buildClusters(footholds));
    }

    private static NavGraph simpleGraph() {
        List<NavNode> nodes = List.of(
                new NavNode(1, 0.0, 0.0, 1, null, NavNodeKind.FOOTHOLD_ENDPOINT),
                new NavNode(2, 100.0, 10.0, 1, null, NavNodeKind.FOOTHOLD_ENDPOINT));
        List<NavEdge> edges = List.of(
                new NavEdge(1, 2, NavEdgeType.WALK, 1.0, 1),
                new NavEdge(2, 1, NavEdgeType.WALK, 1.0, 1));
        return new NavGraph(nodes, edges);
    }

    private Path navFile() {
        return tempDir.resolve(MAP_ID + ".nav");
    }

    private Path debugFile() {
        return tempDir.resolve(MAP_ID + ".debug.txt");
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("timed out waiting for test latch");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting for test latch", exception);
        }
    }
}
