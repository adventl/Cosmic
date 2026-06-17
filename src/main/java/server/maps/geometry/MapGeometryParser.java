package server.maps.geometry;

import provider.Data;
import provider.DataProvider;
import provider.DataProviderFactory;
import provider.DataTool;
import provider.wz.WZFiles;
import tools.StringUtil;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class MapGeometryParser {
    private final DataProvider mapSource;

    public MapGeometryParser() {
        this(DataProviderFactory.getDataProvider(WZFiles.MAP));
    }

    MapGeometryParser(DataProvider mapSource) {
        this.mapSource = Objects.requireNonNull(mapSource);
    }

    public MapGeometry parse(int mapId) {
        Data requestedMapData = getMapData(mapId);
        Data requestedInfoData = requestedMapData.getChildByPath("info");
        int sourceMapId = resolveSourceMapId(mapId, requestedInfoData);
        Data sourceMapData = sourceMapId == mapId ? requestedMapData : getMapData(sourceMapId);
        Data sourceInfoData = sourceMapData.getChildByPath("info");

        List<FootholdSegment> footholds = parseFootholds(sourceMapData);
        List<ClimbableSegment> climbables = parseClimbables(sourceMapData);
        List<FootholdCluster> clusters = FootholdCluster.buildClusters(footholds);

        return new MapGeometry(
                mapId,
                sourceMapId,
                parseBounds(requestedInfoData, requestedMapData, sourceInfoData, sourceMapData),
                footholds,
                climbables,
                clusters);
    }

    private Data getMapData(int mapId) {
        String mapName = getMapName(mapId);
        Data mapData = mapSource.getData(mapName);
        if (mapData == null) {
            throw new IllegalArgumentException("map data not found for " + mapId + " at " + mapName);
        }
        return mapData;
    }

    private int resolveSourceMapId(int requestedMapId, Data requestedInfoData) {
        if (requestedInfoData == null) {
            return requestedMapId;
        }

        String link = DataTool.getString(requestedInfoData.getChildByPath("link"), "");
        if (link.isBlank()) {
            return requestedMapId;
        }
        return Integer.parseInt(link);
    }

    private List<FootholdSegment> parseFootholds(Data mapData) {
        Data footholdRoot = mapData.getChildByPath("foothold");
        if (footholdRoot == null) {
            return List.of();
        }

        List<FootholdSegment> footholds = new ArrayList<>();
        for (Data groupData : footholdRoot) {
            int group = parseNodeName(groupData);
            for (Data categoryData : groupData) {
                int category = parseNodeName(categoryData);
                for (Data footholdData : categoryData) {
                    footholds.add(new FootholdSegment(
                            parseNodeName(footholdData),
                            group,
                            category,
                            DataTool.getInt("x1", footholdData),
                            DataTool.getInt("y1", footholdData),
                            DataTool.getInt("x2", footholdData),
                            DataTool.getInt("y2", footholdData),
                            DataTool.getInt("prev", footholdData),
                            DataTool.getInt("next", footholdData)));
                }
            }
        }

        footholds.sort(Comparator
                .comparingInt(FootholdSegment::group)
                .thenComparingInt(FootholdSegment::category)
                .thenComparingInt(FootholdSegment::id));
        return List.copyOf(footholds);
    }

    private List<ClimbableSegment> parseClimbables(Data mapData) {
        Data ladderRopeRoot = mapData.getChildByPath("ladderRope");
        if (ladderRopeRoot == null) {
            return List.of();
        }

        List<ClimbableSegment> climbables = new ArrayList<>();
        for (Data climbableData : ladderRopeRoot) {
            climbables.add(new ClimbableSegment(
                    parseNodeName(climbableData),
                    DataTool.getInt("x", climbableData),
                    DataTool.getInt("y1", climbableData),
                    DataTool.getInt("y2", climbableData),
                    DataTool.getInt("l", climbableData, 0),
                    DataTool.getInt("uf", climbableData, 0),
                    DataTool.getInt("page", climbableData, 0)));
        }

        climbables.sort(Comparator.comparingInt(ClimbableSegment::id));
        return List.copyOf(climbables);
    }

    private MapGeometryBounds parseBounds(
            Data requestedInfoData,
            Data requestedMapData,
            Data sourceInfoData,
            Data sourceMapData) {
        return lineBounds(requestedInfoData)
                .or(() -> lineBounds(sourceInfoData))
                .or(() -> minimapBounds(requestedMapData))
                .or(() -> minimapBounds(sourceMapData))
                .orElseGet(MapGeometryParser::defaultBounds);
    }

    private Optional<MapGeometryBounds> lineBounds(Data infoData) {
        if (infoData == null) {
            return Optional.empty();
        }

        int top = DataTool.getInt(infoData.getChildByPath("VRTop"));
        int bottom = DataTool.getInt(infoData.getChildByPath("VRBottom"));
        if (top == bottom) {
            return Optional.empty();
        }

        int left = DataTool.getInt(infoData.getChildByPath("VRLeft"));
        int right = DataTool.getInt(infoData.getChildByPath("VRRight"));
        return Optional.of(new MapGeometryBounds(left, top, right, bottom));
    }

    private Optional<MapGeometryBounds> minimapBounds(Data mapData) {
        if (mapData == null) {
            return Optional.empty();
        }

        Data minimapData = mapData.getChildByPath("miniMap");
        if (minimapData == null) {
            return Optional.empty();
        }

        int left = DataTool.getInt(minimapData.getChildByPath("centerX")) * -1;
        int top = DataTool.getInt(minimapData.getChildByPath("centerY")) * -1;
        int width = DataTool.getInt(minimapData.getChildByPath("width"));
        int height = DataTool.getInt(minimapData.getChildByPath("height"));
        if (width <= 0 || height <= 0) {
            return Optional.empty();
        }
        return Optional.of(new MapGeometryBounds(left, top, left + width, top + height));
    }

    private static MapGeometryBounds defaultBounds() {
        int distance = 1 << 18;
        int left = -distance / 2;
        int top = -distance / 2;
        return new MapGeometryBounds(left, top, left + distance, top + distance);
    }

    private static String getMapName(int mapId) {
        String mapName = StringUtil.getLeftPaddedStr(Integer.toString(mapId), '0', 9);
        int area = mapId / 100000000;
        return "Map/Map" + area + "/" + mapName + ".img";
    }

    private static int parseNodeName(Data data) {
        return Integer.parseInt(data.getName());
    }
}
