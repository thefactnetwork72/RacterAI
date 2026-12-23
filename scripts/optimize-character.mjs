import fs from "node:fs";
import { NodeIO } from "@gltf-transform/core";
import { dedup, prune, quantize, weld } from "@gltf-transform/functions";
import sharp from "sharp";

const args = process.argv.slice(2);
const [input, output] = args;
const requireSmaller = args.includes("--require-smaller");
if (!input || !output) throw new Error("Usage: optimize-character.mjs input.glb output.glb [--require-smaller]");

const io = new NodeIO();
const document = await io.read(input);
const root = document.getRoot();
const snapshot = (r) => ({
  animations: r.listAnimations().map(a => a.getName()),
  skins: r.listSkins().length,
  nodes: r.listNodes().length,
  morphTargets: r.listMeshes().reduce((sum, mesh) =>
    sum + mesh.listPrimitives().reduce((n, primitive) => n + primitive.listTargets().length, 0), 0)
});
const before = snapshot(root);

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
  })
);

// Keep alpha textures lossless; resize large textures for mobile. Opaque
// PNG/JPEG textures are converted to efficient JPEG without changing UVs.
let compressedTextures = 0;
for (const texture of root.listTextures()) {
  const source = texture.getImage();
  const mime = texture.getMimeType() || "";
  if (!source || !["image/png", "image/jpeg"].includes(mime)) continue;

  const pipeline = sharp(source, { failOn: "none" }).rotate().resize({
    width: 1536, height: 1536, fit: "inside", withoutEnlargement: true
  });
  const metadata = await sharp(source, { failOn: "none" }).metadata();
  let encoded;
  if (metadata.hasAlpha) {
    encoded = await pipeline.png({ compressionLevel: 9, adaptiveFiltering: true }).toBuffer();
    texture.setMimeType("image/png");
  } else {
    encoded = await pipeline.jpeg({ quality: 84, mozjpeg: true, chromaSubsampling: "4:2:0" }).toBuffer();
    texture.setMimeType("image/jpeg");
  }
  if (encoded.length < source.length) {
    texture.setImage(encoded);
    compressedTextures++;
  }
}

const after = snapshot(document.getRoot());
if (JSON.stringify(before.animations) !== JSON.stringify(after.animations) ||
    before.skins !== after.skins ||
    before.nodes !== after.nodes ||
    before.morphTargets !== after.morphTargets) {
  throw new Error("Optimization changed animation clips, skeleton nodes/skins, or facial morph targets; refusing output");
}

await io.write(output, document);
const inputBytes = fs.statSync(input).size;
let outputBytes = fs.statSync(output).size;
if (outputBytes >= inputBytes) {
  fs.copyFileSync(input, output);
  outputBytes = inputBytes;
}
if (requireSmaller && outputBytes >= inputBytes) {
  throw new Error("No safe size reduction was achieved; original character asset was left unchanged.");
}
console.log(JSON.stringify({
  inputBytes,
  outputBytes,
  savedBytes: inputBytes - outputBytes,
  savedPercent: Number(((inputBytes - outputBytes) / inputBytes * 100).toFixed(2)),
  compressedTextures,
  preservedAnimations: after.animations.length,
  preservedSkins: after.skins,
  preservedNodes: after.nodes,
  preservedMorphTargets: after.morphTargets,
  maxTextureDimension: 1536
}, null, 2));
