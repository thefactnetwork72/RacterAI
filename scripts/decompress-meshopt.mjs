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
await io.write(output, document);
