package qupath.ext.zarr;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import qupath.lib.images.servers.ImageChannel;
import qupath.lib.regions.RegionRequest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TestOmeZarrImageServerBuilder {

    @Test
    void testMissingOmero(@TempDir Path dir) throws Exception {
        var uri = writeImage(dir, "").toUri();
        try (var server = new OmeZarrImageServerBuilder().buildServer(uri)) {
            assertEquals(ImageChannel.getDefaultChannelList(1), server.getMetadata().getChannels());
            var image = server.readRegion(RegionRequest.createInstance(server));
            assertEquals(42, image.getRaster().getSample(1, 0, 0));
        }
    }

    @Test
    void testNamedChannel(@TempDir Path dir) throws Exception {
        var uri = writeImage(dir, """
                "omero": {"channels": [{"label": "Nuclei"}]},
                """).toUri();
        try (var server = new OmeZarrImageServerBuilder().buildServer(uri)) {
            assertEquals("Nuclei", server.getChannel(0).getName());
        }
    }

    // A single uncompressed 2 x 2 uint32 chunk, with or without display metadata.
    private static Path writeImage(Path dir, String omero) throws IOException {
        var root = Files.createDirectory(dir.resolve("labels.zarr"));
        Files.writeString(root.resolve("zarr.json"), """
                {"zarr_format": 3, "node_type": "group", "attributes": {"ome": {
                  "version": "0.5", %s
                  "multiscales": [{
                    "axes": [{"name":"y","type":"space","unit":"micrometer"},
                             {"name":"x","type":"space","unit":"micrometer"}],
                    "datasets": [{"path":"0","coordinateTransformations":[{"type":"scale","scale":[1,1]}]}]
                  }]
                }}}
                """.formatted(omero));
        var array = Files.createDirectory(root.resolve("0"));
        Files.writeString(array.resolve("zarr.json"), """
                {"zarr_format": 3, "node_type": "array", "shape": [2,2], "data_type": "uint32",
                 "dimension_names": ["y","x"], "fill_value": 0,
                 "chunk_grid": {"name":"regular","configuration":{"chunk_shape":[2,2]}},
                 "chunk_key_encoding": {"name":"default","configuration":{"separator":"/"}},
                 "codecs": [{"name":"bytes","configuration":{"endian":"little"}}]}
                """);
        var chunk = Files.createDirectories(array.resolve("c/0")).resolve("0");
        Files.write(chunk, new byte[] {0,0,0,0, 42,0,0,0, 0,0,0,0, 0,0,0,0});
        return root;
    }
}
