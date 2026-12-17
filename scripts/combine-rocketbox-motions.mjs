import fs from "node:fs";

function readGlb(path) {
  const bytes = fs.readFileSync(path);
  if (bytes.toString("ascii", 0, 4) !== "glTF" || bytes.readUInt32LE(4) !== 2) throw new Error(`Invalid GLB: ${path}`);
  let offset = 12, json, bin;
  while (offset + 8 <= bytes.length) {
    const length = bytes.readUInt32LE(offset), type = bytes.readUInt32LE(offset + 4);
    offset += 8;
    const chunk = bytes.subarray(offset, offset + length);
    if (type === 0x4e4f534a) json = JSON.parse(chunk.toString("utf8").trim());
    if (type === 0x004e4942) bin = Buffer.from(chunk);
    offset += length;
  }
  if (!json || !bin) throw new Error(`GLB JSON/BIN missing: ${path}`);
  return { json, bin };
}
function writeGlb(path, json, bin) {
  const jsonBytes = Buffer.from(JSON.stringify(json));
  const paddedJson = Buffer.concat([jsonBytes, Buffer.alloc((4 - jsonBytes.length % 4) % 4, 0x20)]);
  const paddedBin = Buffer.concat([bin, Buffer.alloc((4 - bin.length % 4) % 4)]);
  const total = 12 + 8 + paddedJson.length + 8 + paddedBin.length;
  const header = Buffer.alloc(12); header.write("glTF"); header.writeUInt32LE(2, 4); header.writeUInt32LE(total, 8);
  const jh = Buffer.alloc(8); jh.writeUInt32LE(paddedJson.length); jh.writeUInt32LE(0x4e4f534a, 4);
  const bh = Buffer.alloc(8); bh.writeUInt32LE(paddedBin.length); bh.writeUInt32LE(0x004e4942, 4);
  fs.writeFileSync(path, Buffer.concat([header, jh, paddedJson, bh, paddedBin]));
}
const inputs = process.argv.slice(2, -1);
const output = process.argv.at(-1);
if (inputs.length < 2 || !output) throw new Error("Usage: combine-rocketbox-motions.mjs clip1.glb clip2.glb ... output.glb");
const first = readGlb(inputs[0]);
const combined = structuredClone(first.json);
combined.animations = [];
let binary = Buffer.alloc(0);
const referenceNames = (combined.nodes ?? []).map(node => node.name ?? "");
for (const path of inputs) {
  const source = readGlb(path);
  const names = (source.json.nodes ?? []).map(node => node.name ?? "");
  if (names.length !== referenceNames.length || names.some((name, i) => name !== referenceNames[i])) {
    throw new Error(`Rig node order/name mismatch in ${path}`);
  }
  const byteOffset = binary.length;
  const viewOffset = combined.bufferViews?.length ?? 0;
  const accessorOffset = combined.accessors?.length ?? 0;
  const views = (source.json.bufferViews ?? []).map(view => ({
    ...view, buffer: 0, byteOffset: (view.byteOffset ?? 0) + byteOffset
  }));
  const accessors = (source.json.accessors ?? []).map(accessor => ({
    ...accessor,
    ...(accessor.bufferView !== undefined ? { bufferView: accessor.bufferView + viewOffset } : {}),
    ...(accessor.sparse ? { sparse: {
      ...accessor.sparse,
      indices: { ...accessor.sparse.indices, bufferView: accessor.sparse.indices.bufferView + viewOffset },
      values: { ...accessor.sparse.values, bufferView: accessor.sparse.values.bufferView + viewOffset }
    } } : {})
  }));
  const animations = (source.json.animations ?? []).map(animation => ({
    ...animation,
    samplers: (animation.samplers ?? []).map(sampler => ({
      ...sampler, input: sampler.input + accessorOffset, output: sampler.output + accessorOffset
    })),
    channels: (animation.channels ?? []).map(channel => ({ ...channel }))
  }));
  combined.bufferViews = [...(combined.bufferViews ?? []), ...views];
  combined.accessors = [...(combined.accessors ?? []), ...accessors];
  combined.animations.push(...animations);
  combined.extensionsUsed = [...new Set([...(combined.extensionsUsed ?? []), ...(source.json.extensionsUsed ?? [])])];
  combined.extensionsRequired = [...new Set([...(combined.extensionsRequired ?? []), ...(source.json.extensionsRequired ?? [])])];
  binary = Buffer.concat([binary, source.bin]);
}
combined.buffers = [{ byteLength: binary.length }];
writeGlb(output, combined, binary);
console.log(JSON.stringify({ inputFiles: inputs.length, animations: combined.animations.map(item => item.name), animationCount: combined.animations.length, bytes: fs.statSync(output).size }, null, 2));
