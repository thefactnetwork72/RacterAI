import fs from "node:fs";

function readGlb(path) {
  const bytes = fs.readFileSync(path);
  if (bytes.toString("ascii", 0, 4) !== "glTF" || bytes.readUInt32LE(4) !== 2) throw new Error(`Invalid GLB: ${path}`);
  let offset = 12, json, bin = Buffer.alloc(0);
  while (offset + 8 <= bytes.length) {
    const length = bytes.readUInt32LE(offset), type = bytes.readUInt32LE(offset + 4);
    offset += 8;
    const chunk = bytes.subarray(offset, offset + length);
    if (type === 0x4e4f534a) json = JSON.parse(chunk.toString("utf8").trim());
    if (type === 0x004e4942) bin = Buffer.from(chunk);
    offset += length;
  }
  if (!json) throw new Error(`GLB JSON missing: ${path}`);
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
function align4(buffer) {
  const padding = (4 - buffer.length % 4) % 4;
  return padding ? Buffer.concat([buffer, Buffer.alloc(padding)]) : buffer;
}
const inputs = process.argv.slice(2, -1), output = process.argv.at(-1);
if (inputs.length < 2 || !output) throw new Error("Usage: combine-rocketbox-motions.mjs clip1.glb clip2.glb ... output.glb");
const first = readGlb(inputs[0]);
const referenceNames = (first.json.nodes ?? []).map(node => node.name ?? "");
const combined = {
  asset: { version: "2.0", generator: "RacterAI optimized Rocketbox animation merger" },
  nodes: structuredClone(first.json.nodes ?? []),
  animations: [], bufferViews: [], accessors: [], buffers: [{ byteLength: 0 }],
  extensionsUsed: [], extensionsRequired: []
};
let binary = Buffer.alloc(0);
const copiedViewMaps = new Map();
for (const path of inputs) {
  const source = readGlb(path), json = source.json;
  const names = (json.nodes ?? []).map(node => node.name ?? "");
  if (names.length !== referenceNames.length || names.some((name, i) => name !== referenceNames[i])) throw new Error(`Rig node order/name mismatch in ${path}`);
  const accessorMap = new Map();
  const viewMap = new Map();
  const getView = (oldIndex) => {
    if (viewMap.has(oldIndex)) return viewMap.get(oldIndex);
    const view = (json.bufferViews ?? [])[oldIndex];
    if (!view) throw new Error(`Missing bufferView ${oldIndex} in ${path}`);
    if ((view.buffer ?? 0) !== 0) throw new Error(`Unsupported non-GLB buffer ${view.buffer} in ${path}`);
    const start = view.byteOffset ?? 0, end = start + view.byteLength;
    if (start < 0 || end > source.bin.length) throw new Error(`bufferView ${oldIndex} outside BIN chunk in ${path}`);
    binary = align4(binary);
    const newIndex = combined.bufferViews.length;
    combined.bufferViews.push({ ...view, buffer: 0, byteOffset: binary.length });
    binary = Buffer.concat([binary, source.bin.subarray(start, end)]);
    viewMap.set(oldIndex, newIndex);
    return newIndex;
  };
  const getAccessor = (oldIndex) => {
    if (accessorMap.has(oldIndex)) return accessorMap.get(oldIndex);
    const accessor = (json.accessors ?? [])[oldIndex];
    if (!accessor) throw new Error(`Missing animation accessor ${oldIndex} in ${path}`);
    const next = { ...accessor };
    if (accessor.bufferView !== undefined) next.bufferView = getView(accessor.bufferView);
    if (accessor.sparse) next.sparse = {
      ...accessor.sparse,
      indices: { ...accessor.sparse.indices, bufferView: getView(accessor.sparse.indices.bufferView) },
      values: { ...accessor.sparse.values, bufferView: getView(accessor.sparse.values.bufferView) }
    };
    const index = combined.accessors.length;
    combined.accessors.push(next);
    accessorMap.set(oldIndex, index);
    return index;
  };
  for (const animation of json.animations ?? []) {
    const samplers = (animation.samplers ?? []).map(sampler => ({
      ...sampler, input: getAccessor(sampler.input), output: getAccessor(sampler.output)
    }));
    combined.animations.push({ ...animation, samplers, channels: structuredClone(animation.channels ?? []) });
  }
  combined.extensionsUsed.push(...(json.extensionsUsed ?? []));
  combined.extensionsRequired.push(...(json.extensionsRequired ?? []));
}
combined.extensionsUsed = [...new Set(combined.extensionsUsed)];
combined.extensionsRequired = [...new Set(combined.extensionsRequired)];
combined.buffers[0].byteLength = binary.length;
writeGlb(output, combined, binary);
console.log(JSON.stringify({
  inputFiles: inputs.length, animationCount: combined.animations.length,
  animations: combined.animations.map(item => item.name),
  retainedBufferBytes: binary.length, outputBytes: fs.statSync(output).size
}, null, 2));
