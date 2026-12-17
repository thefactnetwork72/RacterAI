import fs from "node:fs";

function readGlb(path) {
  const bytes = fs.readFileSync(path);
  if (bytes.toString("ascii", 0, 4) !== "glTF" || bytes.readUInt32LE(4) !== 2) {
    throw new Error(`Invalid GLB 2.0: ${path}`);
  }
  let offset = 12;
  let json;
  let bin;
  while (offset + 8 <= bytes.length) {
    const length = bytes.readUInt32LE(offset);
    const type = bytes.readUInt32LE(offset + 4);
    offset += 8;
    const chunk = bytes.subarray(offset, offset + length);
    if (type === 0x4e4f534a) json = JSON.parse(chunk.toString("utf8").trim());
    if (type === 0x004e4942) bin = Buffer.from(chunk);
    offset += length;
  }
  if (!json || !bin) throw new Error(`GLB JSON/BIN chunk missing: ${path}`);
  return { json, bin };
}

function writeGlb(path, json, bin) {
  const jsonBytes = Buffer.from(JSON.stringify(json));
  const jsonPadding = (4 - (jsonBytes.length % 4)) % 4;
  const paddedJson = Buffer.concat([jsonBytes, Buffer.alloc(jsonPadding, 0x20)]);
  const binPadding = (4 - (bin.length % 4)) % 4;
  const paddedBin = Buffer.concat([bin, Buffer.alloc(binPadding)]);
  const total = 12 + 8 + paddedJson.length + 8 + paddedBin.length;
  const header = Buffer.alloc(12);
  header.write("glTF", 0);
  header.writeUInt32LE(2, 4);
  header.writeUInt32LE(total, 8);
  const jsonHeader = Buffer.alloc(8);
  jsonHeader.writeUInt32LE(paddedJson.length, 0);
  jsonHeader.writeUInt32LE(0x4e4f534a, 4);
  const binHeader = Buffer.alloc(8);
  binHeader.writeUInt32LE(paddedBin.length, 0);
  binHeader.writeUInt32LE(0x004e4942, 4);
  fs.writeFileSync(path, Buffer.concat([header, jsonHeader, paddedJson, binHeader, paddedBin]));
}

function nodeKey(name) {
  return String(name ?? "").toLowerCase().replace(/[^a-z0-9]/g, "");
}

const modelPath = process.argv[2];
const motionsPath = process.argv[3];
const outputPath = process.argv[4];
if (!modelPath || !motionsPath || !outputPath) {
  throw new Error("Usage: merge-rocketbox.mjs model.glb motions.glb output.glb");
}

const model = readGlb(modelPath);
const motions = readGlb(motionsPath);
const targetNodes = new Map();
for (let i = 0; i < (model.json.nodes ?? []).length; i++) {
  const key = nodeKey(model.json.nodes[i].name);
  if (key && !targetNodes.has(key)) targetNodes.set(key, i);
}
if (!targetNodes.size) throw new Error("Rocketbox avatar has no named rig nodes");

const sourceToTarget = new Map();
for (let i = 0; i < (motions.json.nodes ?? []).length; i++) {
  const key = nodeKey(motions.json.nodes[i].name);
  if (key && targetNodes.has(key)) sourceToTarget.set(i, targetNodes.get(key));
}

const baseBinLength = model.bin.length;
const viewOffset = model.json.bufferViews?.length ?? 0;
const accessorOffset = model.json.accessors?.length ?? 0;

// Resolve every source buffer (GLB BIN chunk, data URI, or adjacent file)
// into one contiguous payload before copying bufferViews.
const sourceBuffers = [];
const sourceBufferOffsets = [];
let sourceByteLength = 0;
let embeddedBinAssigned = false;
for (let i = 0; i < (motions.json.buffers ?? []).length; i++) {
  const descriptor = motions.json.buffers[i];
  let payload;
  // In GLB 2.0 the embedded BIN chunk belongs to the buffer descriptor
  // without a URI; it is not necessarily buffers[0].
  if (!descriptor.uri) {
    if (embeddedBinAssigned) {
      throw new Error(`Motion GLB buffer layout: descriptors=${JSON.stringify(motions.json.buffers)}, embeddedBinBytes=${motions.bin.length}, buffer1Views=${JSON.stringify((motions.json.bufferViews ?? []).filter(v => v.buffer === 1))}`);
    }
    payload = motions.bin;
    embeddedBinAssigned = true;
  } else if (descriptor.uri.startsWith("data:")) {
    const comma = descriptor.uri.indexOf(",");
    if (comma < 0) throw new Error(`Invalid data URI for motion buffer ${i}`);
    const metadata = descriptor.uri.slice(0, comma);
    const body = descriptor.uri.slice(comma + 1);
    payload = metadata.includes(";base64")
      ? Buffer.from(body, "base64")
      : Buffer.from(decodeURIComponent(body));
  } else if (descriptor.uri) {
    payload = fs.readFileSync(new URL(descriptor.uri, `file://${process.cwd()}/${motionsPath}`).pathname);
  } else {
    throw new Error(`Motion buffer ${i} has no GLB BIN chunk or URI`);
  }
  if (descriptor.byteLength !== undefined && payload.length < descriptor.byteLength) {
    throw new Error(`Motion buffer ${i} is shorter than its declared byteLength`);
  }
  sourceBufferOffsets[i] = sourceByteLength;
  sourceBuffers.push(payload);
  sourceByteLength += payload.length;
}
if (!sourceBuffers.length) throw new Error("Motion GLB contains no buffer descriptors");
const motionBin = Buffer.concat(sourceBuffers);
const sourceViews = motions.json.bufferViews ?? [];
const sourceAccessors = motions.json.accessors ?? [];
const copiedViews = sourceViews.map((view) => {
  const bufferIndex = view.buffer ?? 0;
  if (!sourceBuffers[bufferIndex]) throw new Error(`Motion bufferView references missing buffer ${bufferIndex}`);
  return {
    ...view,
    buffer: 0,
    byteOffset: (view.byteOffset ?? 0) + sourceBufferOffsets[bufferIndex] + baseBinLength
  };
});
const copiedAccessors = sourceAccessors.map((accessor) => ({
  ...accessor,
  ...(accessor.bufferView !== undefined ? { bufferView: accessor.bufferView + viewOffset } : {}),
  ...(accessor.sparse ? {
    sparse: {
      ...accessor.sparse,
      indices: { ...accessor.sparse.indices, bufferView: accessor.sparse.indices.bufferView + viewOffset },
      values: { ...accessor.sparse.values, bufferView: accessor.sparse.values.bufferView + viewOffset }
    }
  } : {})
}));

const accepted = [];
let channelCount = 0;
let mappedChannelCount = 0;
for (const animation of motions.json.animations ?? []) {
  const channels = [];
  const samplers = [];
  const samplerMap = new Map();
  for (const channel of animation.channels ?? []) {
    const mappedNode = sourceToTarget.get(channel.target?.node);
    if (mappedNode === undefined) continue;
    let samplerIndex = samplerMap.get(channel.sampler);
    if (samplerIndex === undefined) {
      const sourceSampler = animation.samplers[channel.sampler];
      if (!sourceSampler) continue;
      samplerIndex = samplers.length;
      samplerMap.set(channel.sampler, samplerIndex);
      samplers.push({
        ...sourceSampler,
        input: sourceSampler.input + accessorOffset,
        output: sourceSampler.output + accessorOffset
      });
    }
    channels.push({ ...channel, sampler: samplerIndex, target: { ...channel.target, node: mappedNode } });
  }
  channelCount += (animation.channels ?? []).length;
  mappedChannelCount += channels.length;
  if (channels.length) accepted.push({ ...animation, samplers, channels });
}
if (!accepted.length) throw new Error("No Rocketbox animation channels matched the Female_Adult_08 skeleton");
const mappingRatio = mappedChannelCount / Math.max(1, channelCount);
if (mappingRatio < 0.90) {
  throw new Error(`Only ${Math.round(mappingRatio * 100)}% of motion channels matched avatar bones; refusing unsafe retarget`);
}

model.json.bufferViews = [...(model.json.bufferViews ?? []), ...copiedViews];
model.json.accessors = [...(model.json.accessors ?? []), ...copiedAccessors];
model.json.animations = [...(model.json.animations ?? []), ...accepted.map((animation) => ({
  ...animation,
  name: `Rocketbox · ${animation.name ?? "Motion"}`
}))];
model.json.buffers[0].byteLength = baseBinLength + motionBin.length;
model.json.extensionsUsed = [...new Set([...(model.json.extensionsUsed ?? []), ...(motions.json.extensionsUsed ?? [])])];
model.json.extensionsRequired = [...new Set([...(model.json.extensionsRequired ?? []), ...(motions.json.extensionsRequired ?? [])])];
const combinedBin = Buffer.concat([model.bin, motionBin]);
writeGlb(outputPath, model.json, combinedBin);

const morphCount = (model.json.meshes ?? []).reduce((sum, mesh) =>
  sum + Math.max(0, ...(mesh.primitives ?? []).map((primitive) => primitive.targets?.length ?? 0)), 0);
if (accepted.length < 20) throw new Error(`Expected at least 20 converted clips, found ${accepted.length}`);
if (morphCount < 50) throw new Error(`Expected facial blendshapes, found only ${morphCount}`);
console.log(JSON.stringify({
  avatar: "Female_Adult_08",
  animations: accepted.map((animation) => animation.name),
  animationCount: accepted.length,
  mappedChannels: mappedChannelCount,
  totalChannels: channelCount,
  morphTargetsPerMeshMax: morphCount,
  outputBytes: fs.statSync(outputPath).size
}, null, 2));
