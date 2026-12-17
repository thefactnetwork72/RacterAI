import fs from "node:fs";
import { NodeIO } from "@gltf-transform/core";
import { dedup, prune, quantize, textureResize, weld } from "@gltf-transform/functions";

const [input, output] = process.argv.slice(2);
if (!input || !output) throw new Error("Usage: optimize-character.mjs input.glb output.glb");

const io = new NodeIO();
const document = await io.read(input);
const root = document.getRoot();
const before = {
  animations: root.listAnimations().map(animation => animation.getName()),
  skins: root.listSkins().length,
  nodes: root.listNodes().length,
  morphTargets: root.listMeshes().reduce((sum, mesh) =>
    sum + mesh.listPrimitives().reduce((n, primitive) => n + primitive.listTargets().length, 0), 0)
};

await document.transform(
  dedup(),
  prune(),
  weld(),
  quantize({
    quantizePosition: 14,
    quantizeNormal: 10,
    quantizeTexcoord: 12,
    quantizeColor: 8,
    quantizeWeight: 8,
    quantizeGeneric: 12
  }),
  textureResize({ size: [2048, 2048] })
);

const afterRoot = document.getRoot();
const after = {
  animations: afterRoot.listAnimations().map(animation => animation.getName()),
  skins: afterRoot.listSkins().length,
  nodes: afterRoot.listNodes().length,
  morphTargets: afterRoot.listMeshes().reduce((sum, mesh) =>
    sum + mesh.listPrimitives().reduce((n, primitive) => n + primitive.listTargets().length, 0), 0)
};
if (JSON.stringify(before.animations) !== JSON.stringify(after.animations) ||
    before.skins !== after.skins ||
    before.nodes !== after.nodes ||
    before.morphTargets !== after.morphTargets) {
  throw new Error("Optimization changed animation clips, skeleton nodes/skins, or facial morph targets; refusing output");
}
await io.write(output, document);
const inputBytes = fs.statSync(input).size;
const outputBytes = fs.statSync(output).size;
if (outputBytes >= inputBytes) {
  fs.copyFileSync(input, output);
}
console.log(JSON.stringify({
  inputBytes,
  outputBytes: fs.statSync(output).size,
  savedBytes: inputBytes - fs.statSync(output).size,
  preservedAnimations: after.animations.length,
  preservedSkins: after.skins,
  preservedNodes: after.nodes,
  preservedMorphTargets: after.morphTargets,
  textureMaxDimension: 2048
}, null, 2));
