package com.wf.gemrender.gltf.meshopt;

import com.wf.gemrender.vendor.jgltf.model.AccessorFloatData;
import com.wf.gemrender.vendor.jgltf.model.GltfModel;
import com.wf.gemrender.vendor.jgltf.model.MeshPrimitiveModel;
import com.wf.gemrender.vendor.jgltf.model.io.GltfModelReader;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@code GEMRENDER_MESHOPT_CORPUS=<dir>[:<dir>..]}: every glb under it expands, parses, and its float data is finite. */
class MeshoptCorpusTest {
    @Test
    void corpusLoads() throws IOException {
        String env = System.getenv("GEMRENDER_MESHOPT_CORPUS");
        Assumptions.assumeTrue(env != null, "GEMRENDER_MESHOPT_CORPUS unset");
        List<String> bad = new ArrayList<>();
        int files = 0;
        for (String dir : env.split(":")) {
            try (Stream<Path> walk = Files.walk(Path.of(dir))) {
                for (Path file : walk.filter(p -> p.toString().endsWith(".glb")).toList()) {
                    files++;
                    try {
                        GltfModel model = new GltfModelReader().readWithoutReferences(
                                new ByteArrayInputStream(MeshoptGlb.expand(Files.readAllBytes(file))));
                        for (var mesh : model.getMeshModels()) {
                            for (MeshPrimitiveModel primitive : mesh.getMeshPrimitiveModels()) {
                                for (String attribute : new String[]{"POSITION", "NORMAL", "TEXCOORD_0"}) {
                                    var accessor = primitive.getAttributes().get(attribute);
                                    if (accessor == null) {
                                        continue;
                                    }
                                    if (!(accessor.getAccessorData() instanceof AccessorFloatData data)
                                            && !attribute.equals("TEXCOORD_0")) {
                                        throw new IllegalStateException(attribute + " not float");
                                    }
                                    if (accessor.getAccessorData() instanceof AccessorFloatData data) {
                                        for (int i = 0; i < data.getTotalNumComponents(); i++) {
                                            if (!Float.isFinite(data.get(i))) {
                                                throw new IllegalStateException(attribute + " non-finite");
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        for (var animation : model.getAnimationModels()) {
                            for (var channel : animation.getChannels()) {
                                if (!(channel.sampler().output().getAccessorData() instanceof AccessorFloatData)) {
                                    throw new IllegalStateException("animation output not float");
                                }
                            }
                        }
                    } catch (Exception e) {
                        bad.add(file + ": " + e);
                    }
                }
            }
        }
        assertTrue(files > 0);
        assertTrue(bad.isEmpty(), bad.size() + " of " + files + " failed:\n" + String.join("\n", bad.subList(0, Math.min(10, bad.size()))));
    }
}
