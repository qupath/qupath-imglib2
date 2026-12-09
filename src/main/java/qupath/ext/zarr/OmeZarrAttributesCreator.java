package qupath.ext.zarr;

import java.util.LinkedHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qupath.lib.common.ColorTools;
import qupath.lib.images.servers.ImageServerMetadata;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * Create attributes of a OME-Zarr file as described by version 0.4 of the specifications of the
 * <a href="https://ngff.openmicroscopy.org/0.4/index.html">Next-generation file formats (NGFF)</a>.
 */
class OmeZarrAttributesCreator {

    private static final Logger logger = LoggerFactory.getLogger(OmeZarrAttributesCreator.class);
    private static final String VERSION = "0.5";
    private final ImageServerMetadata metadata;

    /**
     * Create an instance of the attributes' creator.
     *
     * @param metadata  the metadata of the image
     */
    public OmeZarrAttributesCreator(ImageServerMetadata metadata) {
        this.metadata = metadata;
    }

    /**
     * @return an unmodifiable map of attributes describing the zarr group that should
     * be at the root of the image files
     */
    public Map<String, Object> getGroupAttributes() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("version", VERSION);
        Map<String, Object> multiscales = new LinkedHashMap<>() {
            {
                put("axes", ZarrWriterUtils.getAxes(metadata));
                put("datasets", getDatasets());
                put("version", VERSION);
            }
        };

        Map<String, Object> omero = new LinkedHashMap<>() {
            {
                put("version", VERSION);
                put("channels", getChannels());
                put("rdefs", Map.of(
                    "defaultT", 0,
                    "defaultZ", 0,
                    "model", "color"
                ));
            }
        };
        var name = metadata.getName();
        if (name == null) {
            logger.debug("Image has null name");
        } else {
            omero.put("name", name);
            multiscales.put("name", name);
        }

        out.put("multiscales", List.of(multiscales));
        out.put("omero", omero);
        if (metadata.getChannelType() == ImageServerMetadata.ChannelType.CLASSIFICATION) {
            out.putAll(getLabelInfo());
        }
        return Map.of("ome", out);
    }

    private Map<String, Object> getLabelInfo() {
        List<Map<String, Object>> colors = metadata.getClassificationLabels().entrySet()
                .stream().map(
                        es -> Map.<String, Object>of(
                        "label-value", es.getKey(),
                        "rgba",
                            new int[] {
                                    ColorTools.red(es.getValue().getColor()),
                                    ColorTools.green(es.getValue().getColor()),
                                    ColorTools.blue(es.getValue().getColor()),
                                    ColorTools.alpha(es.getValue().getColor())
                            }
                        )
                )
                .toList();
        List<Map<String, Object>> props = metadata.getClassificationLabels().entrySet()
                .stream().map(es -> Map.<String, Object>of(
                        "label-value", es.getKey(),
                        "class", es.getValue().toString())
                ).toList();
        return Map.of("image-label", Map.of("colors",  colors, "properties", props));
    }

    /**
     * @return an unmodifiable map of attributes describing a zarr array corresponding to
     * a level of the image
     */
    public Map<String, Object> getLevelAttributes() {
        List<String> arrayDimensions = new ArrayList<>();
        if (metadata.getSizeT() > 1) {
            arrayDimensions.add("t");
        }
        if (metadata.getSizeC() > 1) {
            arrayDimensions.add("c");
        }
        if (metadata.getSizeZ() > 1) {
            arrayDimensions.add("z");
        }
        arrayDimensions.add("y");
        arrayDimensions.add("x");

        return Map.of("_ARRAY_DIMENSIONS", arrayDimensions);
    }

    private List<Map<String, Object>> getDatasets() {
        double[] downsamples = metadata.getPreferredDownsamplesArray();

        return IntStream.range(0, downsamples.length)
                .mapToObj(level -> Map.of(
                        "path", String.valueOf(level),
                        "coordinateTransformations", List.of(getCoordinateTransformation((float) downsamples[level]))
                ))
                .toList();
    }

    private List<Map<String, Object>> getChannels() {
        Object maxValue = metadata.isRGB() ? 255 : switch (metadata.getPixelType()) {
            case UINT8 -> 255;
            case INT8 -> Byte.MAX_VALUE;
            case UINT16 -> 65535;
            case INT16 -> Short.MAX_VALUE;
            case UINT32 -> (2 * (long)Integer.MAX_VALUE) + 1;
            case INT32 -> Integer.MAX_VALUE;
            case FLOAT32 -> Float.MAX_VALUE;
            case FLOAT64 -> Double.MAX_VALUE;
        };

        return metadata.getChannels().stream()
                .map(channel -> Map.of(
                        "active", true,
                        "coefficient", 1d,
                        "color", String.format(
                                "%02X%02X%02X",
                                ColorTools.unpackRGB(channel.getColor())[0],
                                ColorTools.unpackRGB(channel.getColor())[1],
                                ColorTools.unpackRGB(channel.getColor())[2]
                        ),
                        "family", "linear",
                        "inverted", false,
                        "label", channel.getName(),
                        "window", Map.of(
                                "start", 0d,
                                "end", maxValue,
                                "min", 0d,
                                "max", maxValue
                        )
                ))
                .toList();
    }



    private Map<String, Object> getCoordinateTransformation(float downsample) {
        List<Float> scales = new ArrayList<>();
        if (metadata.getSizeT() > 1) {
            if (!Double.isNaN(metadata.getPixelCalibration().getTimepoint(0)) && !Double.isNaN(metadata.getPixelCalibration().getTimepoint(1))) {
                scales.add((float) (metadata.getPixelCalibration().getTimepoint(1) - metadata.getPixelCalibration().getTimepoint(0)));
            } else {
                scales.add(1F);
            }
        }
        if (metadata.getSizeC() > 1) {
            scales.add(1F);
        }
        if (metadata.getSizeZ() > 1) {
            scales.add(metadata.getPixelCalibration().getZSpacing().floatValue());
        }
        scales.add(metadata.getPixelCalibration().getPixelHeight().floatValue() * downsample);
        scales.add(metadata.getPixelCalibration().getPixelWidth().floatValue() * downsample);

        return Map.of(
                "type", "scale",
                "scale", scales
        );
    }
}
