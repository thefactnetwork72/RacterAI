import { createHash } from "node:crypto";
import { mkdir, writeFile } from "node:fs/promises";
import { join } from "node:path";

const CATALOGUE_URL = "https://raw.githubusercontent.com/ch-bas/rocketbox-threejs/a50fabd893809810970ff769b50ee023ac4d7952/pipeline/animations.json";
const AVATARS_URL = "https://raw.githubusercontent.com/ch-bas/rocketbox-threejs/a50fabd893809810970ff769b50ee023ac4d7952/pipeline/avatars.json";
const OUTPUT = "build/rocketbox-extra/fbx";
const CLIPS = [
  "idle_breathe_02", "idle_breathe_03", "idle_look_around_02",
  "idle_look_around_03", "idle_neutral_02", "idle_neutral_03",
  "idle_neutral_04", "idle_waiting_01", "idle_nervous_01",
  "idle_stretch_arms_01", "idle_touch_hair_01", "idle_scratch_head_01",
  "idle_roll_head_01", "gestic_listen_accept_01", "gestic_listen_deny_01",
  "gestic_listen_excited_01", "gestic_listen_nervous_01",
  "gestic_listen_sad_01", "gestic_listen_neutral_02",
  "gestic_talk_neutral_02", "gestic_talk_excited_01",
  "gestic_talk_relaxed_01", "gestic_talk_sad_01",
  "gestic_talk_nervous_01", "gestic_talk_angry_01",
  "gestic_presentation_left_01", "gestic_presentation_right_01",
  "gestic_thoughtful_01", "gestic_laugh_low", "gestic_laugh_loud",
  "gestic_shrug_01", "wave_02", "cheer_01", "claphands_01",
  "dancing_affective", "dancing_silly",\n  "sit_chair_idle_relaxed_01", "sit_chair_idle_waiting_01",\n  "sit_chair_gestic_thoughtful", "sit_chair_gestic_shrug_01",\n  "sit_table_idle_relaxed_01", "sit_table_idle_waiting_01",\n  "sit_table_gestic_thoughtful", "sit_table_gestic_shrug_01"
];

async function getJson(url) {
  const response = await fetch(url);
  if (!response.ok) throw new Error(`HTTP ${response.status}: ${url}`);
  return response.json();
}
function gitBlobSha(bytes) {
  return createHash("sha1").update(Buffer.concat([Buffer.from(`blob ${bytes.length}\0`), bytes])).digest("hex");
}
async function downloadVerified(url, output, expectedSize, expectedSha) {
  let lastError;
  for (let attempt = 1; attempt <= 5; attempt++) {
    try {
      const response = await fetch(url);
      if (!response.ok) throw new Error(`HTTP ${response.status} for ${url}`);
      const bytes = Buffer.from(await response.arrayBuffer());
      if (bytes.length !== expectedSize) throw new Error(`size mismatch ${bytes.length}/${expectedSize}: ${url}`);
      const sha = gitBlobSha(bytes);
      if (sha !== expectedSha) throw new Error(`SHA mismatch ${sha}/${expectedSha}: ${url}`);
      await writeFile(output, bytes);
      return bytes.length;
    } catch (error) {
      lastError = error;
      if (attempt < 5) await new Promise(resolve => setTimeout(resolve, attempt * 1500));
    }
  }
  throw lastError;
}

const [catalogue, avatars] = await Promise.all([getJson(CATALOGUE_URL), getJson(AVATARS_URL)]);
const entries = new Map(catalogue.variants.flatMap(variant =>
  variant.files.map(file => [file.id, { ...file, variant: variant.variant, folder: variant.folder }])
));
await mkdir(OUTPUT, { recursive: true });
const total = [];
for (const clip of CLIPS) {
  const id = `f_${clip}`;
  const entry = entries.get(id);
  if (!entry) throw new Error(`Missing female animation in upstream catalogue: ${id}`);
  if (entry.variant !== "static") throw new Error(`Expected in-place static clip, got ${entry.variant}: ${id}`);
  const url = `https://raw.githubusercontent.com/${catalogue.repository}/${catalogue.commit}/${entry.folder}/${entry.file}`;
  const path = join(OUTPUT, `${clip}.fbx`);
  const size = await downloadVerified(url, path, entry.size, entry.sha);
  total.push({ clip, size });
}
const rig = avatars.avatars.find(item => item.id === "Female_Adult_01");
if (!rig?.body?.sha) throw new Error("Female_Adult_01 reference rig is missing from the upstream catalogue");
const rigUrl = `https://raw.githubusercontent.com/${avatars.repository}/${avatars.commit}/${rig.path}/${rig.body.path}`;
const rigPath = join(OUTPUT, "Female_Adult_01.fbx");
await downloadVerified(rigUrl, rigPath, rig.body.size, rig.body.sha);
console.log(JSON.stringify({ downloadedClips: total.length, totalBytes: total.reduce((sum, item) => sum + item.size, 0), rig: "Female_Adult_01", clips: total.map(item => item.clip) }, null, 2));
