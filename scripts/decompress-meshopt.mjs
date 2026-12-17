import { NodeIO } from "@gltf-transform/core";
import { EXTMeshoptCompression } from "@gltf-transform/extensions";
import { MeshoptDecoder } from "meshoptimizer";

const input = process.argv[2];
const output = process.argv[3];
if (!input || !output) {
  throw new Error("Usage: decompress-meshopt.mjs input.glb output.glb");
}

await MeshoptDecoder.ready;
const io = new NodeIO()
  .registerExtensions([EXTMeshoptCompression])
  .registerDependencies({ "meshopt.decoder": MeshoptDecoder });

const document = await io.read(input);
// Reading with MeshoptDecoder expands each compressed bufferView into its
// fallback buffer. Remove the compression extension before writing so the
// output is a plain GLB that Android Filament can load without a meshopt decoder.
for (const extension of document.getRoot().listExtensionsUsed()) {
  extension.dispose();
}
await io.write(output, document);
