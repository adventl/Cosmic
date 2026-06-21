package server.maps.nav;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import provider.wz.WZFiles;
import server.maps.geometry.ClimbableSegment;
import server.maps.geometry.MapGeometry;
import server.maps.geometry.MapGeometryParser;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

public final class NavigationManager {
    public static final int MOVEMENT_PROFILE_VERSION = 1;
    public static final int GRAPH_BUILDER_VERSION = 1;

    private static final Logger log = LoggerFactory.getLogger(NavigationManager.class);

    private static final class RuntimeHolder {
        private static final NavigationManager INSTANCE = new NavigationManager();
    }

    private final ConcurrentHashMap<Integer, NavGraph> graphsByMapId = new ConcurrentHashMap<>();
    private final Supplier<Path> navRootResolver;
    private final Function<Integer, MapGeometry> geometryParser;
    private final BiFunction<MapGeometry, MovementProfile, NavGraph> graphBuilder;
    private final WZNavV1Codec codec;
    private final MovementProfile movementProfile;
    private final int movementProfileVersion;
    private final int graphBuilderVersion;
    private final boolean writeDebugFiles;

    public NavigationManager() {
        this(
                NavigationManager::activeWzNavRoot,
                new MapGeometryParser()::parse,
                new MapNavGraphBuilder()::build,
                new WZNavV1Codec(),
                MovementProfile.basicWalkerClimberJumper(),
                MOVEMENT_PROFILE_VERSION,
                GRAPH_BUILDER_VERSION,
                true);
    }

    public static NavigationManager getInstance() {
        return RuntimeHolder.INSTANCE;
    }

    NavigationManager(
            Path navRoot,
            Function<Integer, MapGeometry> geometryParser,
            BiFunction<MapGeometry, MovementProfile, NavGraph> graphBuilder) {
        this(
                () -> navRoot,
                geometryParser,
                graphBuilder,
                new WZNavV1Codec(),
                MovementProfile.basicWalkerClimberJumper(),
                MOVEMENT_PROFILE_VERSION,
                GRAPH_BUILDER_VERSION,
                true);
    }

    NavigationManager(
            Supplier<Path> navRootResolver,
            Function<Integer, MapGeometry> geometryParser,
            BiFunction<MapGeometry, MovementProfile, NavGraph> graphBuilder,
            WZNavV1Codec codec,
            MovementProfile movementProfile,
            int movementProfileVersion,
            int graphBuilderVersion,
            boolean writeDebugFiles) {
        this.navRootResolver = Objects.requireNonNull(navRootResolver);
        this.geometryParser = Objects.requireNonNull(geometryParser);
        this.graphBuilder = Objects.requireNonNull(graphBuilder);
        this.codec = Objects.requireNonNull(codec);
        this.movementProfile = Objects.requireNonNull(movementProfile);
        this.movementProfileVersion = movementProfileVersion;
        this.graphBuilderVersion = graphBuilderVersion;
        this.writeDebugFiles = writeDebugFiles;
    }

    public NavGraph getGraph(int mapId) {
        return graphsByMapId.computeIfAbsent(mapId, this::loadOrBuildUnchecked);
    }

    public Optional<NavGraph> getCachedGraph(int mapId) {
        return Optional.ofNullable(graphsByMapId.get(mapId));
    }

    public void clearCache() {
        graphsByMapId.clear();
    }

    public void clearMap(int mapId) {
        graphsByMapId.remove(mapId);
    }

    private NavGraph loadOrBuildUnchecked(int mapId) {
        try {
            return loadOrBuild(mapId);
        } catch (IOException exception) {
            throw new UncheckedIOException("failed to load or build nav graph for map " + mapId, exception);
        }
    }

    private NavGraph loadOrBuild(int mapId) throws IOException {
        Path navRoot = navRootResolver.get();
        Path navFile = navRoot.resolve(mapId + ".nav");
        MapGeometry geometry = geometryParser.apply(mapId);
        WZNavV1Codec.Metadata expectedMetadata = metadataFor(geometry);

        if (Files.exists(navFile)) {
            NavGraph loaded = tryLoadCompatible(navFile, expectedMetadata);
            if (loaded != null) {
                return loaded;
            }
        }

        return buildAndWrite(mapId, navRoot, navFile, geometry, expectedMetadata);
    }

    private NavGraph tryLoadCompatible(Path navFile, WZNavV1Codec.Metadata expectedMetadata) {
        long started = System.nanoTime();
        try {
            WZNavV1Codec.NavFile navFileData = codec.read(navFile);
            if (!navFileData.metadata().isCompatibleWith(expectedMetadata)) {
                log.info(
                        "Ignoring incompatible nav cache {}: {}",
                        navFile,
                        compatibilityFailure(navFileData.metadata(), expectedMetadata));
                return null;
            }

            NavGraph graph = navFileData.graph();
            log.info(
                    "Loaded nav graph for map {} from {} in {} ms ({} nodes, {} edges)",
                    expectedMetadata.requestedMapId(),
                    navFile,
                    elapsedMillis(started),
                    graph.nodes().size(),
                    graph.edges().size());
            return graph;
        } catch (IOException | RuntimeException exception) {
            log.warn("Ignoring unreadable nav cache {}; rebuilding once", navFile, exception);
            return null;
        }
    }

    private NavGraph buildAndWrite(
            int mapId,
            Path navRoot,
            Path navFile,
            MapGeometry geometry,
            WZNavV1Codec.Metadata metadata) throws IOException {
        long started = System.nanoTime();
        NavGraph graph = graphBuilder.apply(geometry, movementProfile);
        log.info(
                "Built nav graph for map {} in {} ms ({} nodes, {} edges)",
                mapId,
                elapsedMillis(started),
                graph.nodes().size(),
                graph.edges().size());

        try {
            Files.createDirectories(navRoot);
            codec.write(navFile, graph, metadata);
            if (writeDebugFiles) {
                Files.writeString(debugFile(navRoot, mapId), debugText(geometry, graph), StandardCharsets.UTF_8);
            }
        } catch (IOException exception) {
            log.warn("Failed to write nav cache for map {}; returning built in-memory graph", mapId, exception);
        }
        return graph;
    }

    private WZNavV1Codec.Metadata metadataFor(MapGeometry geometry) {
        return new WZNavV1Codec.Metadata(
                geometry.requestedMapId(),
                geometry.sourceMapId(),
                movementProfileVersion,
                graphBuilderVersion,
                "sourceMapId=" + geometry.sourceMapId());
    }

    private String compatibilityFailure(WZNavV1Codec.Metadata actual, WZNavV1Codec.Metadata expected) {
        StringBuilder builder = new StringBuilder();
        appendMismatch(builder, "requestedMapId", actual.requestedMapId(), expected.requestedMapId());
        appendMismatch(builder, "sourceMapId", actual.sourceMapId(), expected.sourceMapId());
        appendMismatch(builder, "movementProfileVersion", actual.movementProfileVersion(), expected.movementProfileVersion());
        appendMismatch(builder, "graphBuilderVersion", actual.graphBuilderVersion(), expected.graphBuilderVersion());
        if (builder.isEmpty()) {
            return "metadata mismatch";
        }
        return builder.toString();
    }

    private void appendMismatch(StringBuilder builder, String name, int actual, int expected) {
        if (actual == expected) {
            return;
        }
        if (!builder.isEmpty()) {
            builder.append(", ");
        }
        builder.append(name)
                .append(" actual=")
                .append(actual)
                .append(" expected=")
                .append(expected);
    }

    private String debugText(MapGeometry geometry, NavGraph graph) {
        String lineSeparator = System.lineSeparator();
        StringBuilder builder = new StringBuilder();
        builder.append("requested map ID: ").append(geometry.requestedMapId()).append(lineSeparator);
        builder.append("geometry source map ID: ").append(geometry.sourceMapId()).append(lineSeparator);
        builder.append("node count by kind:").append(lineSeparator);
        Map<NavNodeKind, Integer> nodeCounts = countNodesByKind(graph);
        for (NavNodeKind kind : NavNodeKind.values()) {
            builder.append("  ").append(kind.name()).append(": ").append(nodeCounts.getOrDefault(kind, 0)).append(lineSeparator);
        }
        builder.append("edge count by type:").append(lineSeparator);
        for (NavEdgeType type : NavEdgeType.values()) {
            builder.append("  ").append(type.name()).append(": ").append(graph.edgeCount(type)).append(lineSeparator);
        }
        builder.append("unattached climbables: ").append(unattachedClimbableIds(geometry, graph)).append(lineSeparator);
        builder.append("rejected jump summary: not recorded").append(lineSeparator);
        builder.append("cluster count: ").append(geometry.clusters().size()).append(lineSeparator);
        builder.append("warnings: none").append(lineSeparator);
        return builder.toString();
    }

    private Map<NavNodeKind, Integer> countNodesByKind(NavGraph graph) {
        Map<NavNodeKind, Integer> counts = new EnumMap<>(NavNodeKind.class);
        for (NavNode node : graph.nodes()) {
            counts.merge(node.kind(), 1, Integer::sum);
        }
        return counts;
    }

    private Set<Integer> unattachedClimbableIds(MapGeometry geometry, NavGraph graph) {
        Set<Integer> unattached = new LinkedHashSet<>();
        for (ClimbableSegment climbable : geometry.climbables()) {
            if (!hasWalkAttachment(graph, climbable.id())) {
                unattached.add(climbable.id());
            }
        }
        return unattached;
    }

    private boolean hasWalkAttachment(NavGraph graph, int climbableId) {
        for (NavNode node : graph.nodes()) {
            if (!Objects.equals(node.climbableId(), climbableId)) {
                continue;
            }
            boolean hasWalkEdge = graph.outgoingEdges(node.id()).stream()
                    .anyMatch(edge -> edge.type() == NavEdgeType.WALK);
            if (hasWalkEdge) {
                return true;
            }
        }
        return false;
    }

    private static Path activeWzNavRoot() {
        return WZFiles.MAP.getFile().getParent().resolve("WZNavV1");
    }

    private static Path debugFile(Path navRoot, int mapId) {
        return navRoot.resolve(mapId + ".debug.txt");
    }

    private static long elapsedMillis(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000L;
    }
}
