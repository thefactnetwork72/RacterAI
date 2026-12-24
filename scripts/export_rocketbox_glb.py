"""Convert one Microsoft Rocketbox avatar from FBX to glTF (GLB).

Run with Blender, without its window:

    Blender -b -P pipeline/convert.py -- \
        --input  cache/Adults/Female_Adult_01/Export \
        --name   Female_Adult_01 \
        --output out/raw/Female_Adult_01.glb \
        [--report out/raw/Female_Adult_01.json] [--alpha blend|clip]

The input folder is an avatar's `Export` folder; its textures are read from
the sibling `Textures` folder. The facial FBX (`<Name>_facial.fbx`, body plus
facial blendshapes) is used when present, else the plain `<Name>.fbx`.

What the script does to the 3ds Max export:

* materials are rebuilt from the textures on disk (the FBX points at
  `D:/temp/...` paths; the file names it gives are looked up in `Textures/`,
  then `<material>_<map>[_<variant>].tga`): colour, normal map, and the
  specular map turned into a roughness map; the base colour factor is white,
  so the texture is not multiplied by the diffuse colour Max stored. A
  material without a colour map is listed in the report (`missingColor`),
  and build.mjs fails the avatar;
* the hair/eyelash material (`*_opacity`) and any material whose colour map
  is an `*_opacity_color` map (glasses) take their alpha from it, are
  double-sided (hair is also fully rough, so it does not shine like glass);
  body and head are opaque with alpha 1, so nothing fades out;
* the armature object's 0.01 scale and -90 degree turn and the mesh's parent
  offset are applied, so the root is an identity node in metres, the avatar
  stands on the origin and faces +Z in glTF. The rest pose is the bind pose
  (the 3ds Max Biped A-pose); the one-frame "Take 001" is dropped;
* skin weights are limited to 4 per vertex and normalised; the two unused
  vertex colour layers are removed;
* shape keys are kept and exported as morph targets (with normals).
"""

import argparse
import json
import math
import os
import re
import sys

import bmesh
import bpy
import numpy as np
from mathutils import kdtree
from mathutils import Matrix, Vector


def parse_args():
    argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
    p = argparse.ArgumentParser(prog="convert.py")
    p.add_argument("--input", required=True, help="the avatar's Export folder")
    p.add_argument("--name", required=True, help="avatar name, e.g. Female_Adult_01")
    p.add_argument("--output", required=True, help="GLB to write")
    p.add_argument("--report", help="JSON file with what was found in the FBX")
    p.add_argument("--alpha", choices=("blend", "clip"), default="blend",
                   help="alpha mode of the hair/eyelash material")
    p.add_argument("--no-roughness", action="store_true",
                   help="drop the specular maps instead of turning them into roughness")
    return p.parse_args(argv)


def log(*a):
    print("[convert]", *a, flush=True)


# --------------------------------------------------------------------------- import

def import_fbx(folder, name):
    facial = os.path.join(folder, f"{name}_facial.fbx")
    plain = os.path.join(folder, f"{name}.fbx")
    src = facial if os.path.exists(facial) else plain
    if not os.path.exists(src):
        raise SystemExit(f"no FBX for {name} in {folder}")
    bpy.ops.wm.read_factory_settings(use_empty=True)
    # Keep the Biped's own bone axes (no automatic orientation), so the
    # skeleton matches the Rocketbox animation FBX files bone for bone.
    bpy.ops.import_scene.fbx(filepath=src, use_anim=False, automatic_bone_orientation=False,
                             ignore_leaf_bones=False, use_image_search=False)
    return src


# --------------------------------------------------------------------------- inspection


def select_mobile_lod(meshes):
    """Prefer an authored Rocketbox LOD; otherwise build a safe mobile mesh LOD."""
    priorities = ("midpoly", "lowpoly", "ultralowpoly", "hipoly")
    available = {
        level: [o for o in meshes if f"_{level}_" in o.name.lower()]
        for level in priorities
    }
    chosen = next((level for level in priorities if available[level]), None)
    if chosen:
        keep = available[chosen]
        for obj in meshes:
            if obj not in keep:
                bpy.data.objects.remove(obj, do_unlink=True)
        log(f"Mobile LOD: {chosen}; kept {len(keep)} mesh objects")
        return keep, chosen

    # Female_Adult_08 facial export has no separately named LOD meshes.
    # Decimate static/body meshes, but preserve face blendshapes exactly.
    changed = []
    for obj in meshes:
        if obj.data.shape_keys and len(obj.data.shape_keys.key_blocks) > 1:
            log(f"Preserving facial morph mesh without decimation: {obj.name}")
            continue
        before = len(obj.data.polygons)
        if before < 500:
            continue
        modifier = obj.modifiers.new("RacterAI_Mobile_Decimate", "DECIMATE")
        modifier.ratio = 0.58
        modifier.use_collapse_triangulate = True
        bpy.context.view_layer.objects.active = obj
        obj.select_set(True)
        try:
            bpy.ops.object.modifier_apply(modifier=modifier.name)
            changed.append(f"{obj.name}:{before}->{len(obj.data.polygons)}")
        except Exception as exc:
            obj.modifiers.remove(modifier)
            log(f"Decimation skipped for {obj.name}: {exc}")
        finally:
            obj.select_set(False)
    log("Generated mobile LOD: " + (", ".join(changed) if changed else "no safe meshes to decimate"))
    return meshes, "generated-mobile-decimated"


def limit_texture_resolution(max_dimension=1024):
    """Resize embedded PBR textures for mobile while preserving colour and alpha."""
    changed = []
    seen = set()
    for image in bpy.data.images:
        if image.source != "FILE" or image.name in seen:
            continue
        seen.add(image.name)
        width, height = image.size
        largest = max(width, height)
        if largest > max_dimension:
            scale = max_dimension / largest
            image.scale(max(1, round(width * scale)), max(1, round(height * scale)))
            changed.append(f"{image.name}:{width}x{height}->{image.size[0]}x{image.size[1]}")
    log("Texture downscale: " + (", ".join(changed) if changed else "none needed"))
    return changed


def describe(arm, meshes, src):
    info = {"source": os.path.basename(src), "objects": [], "meshes": [], "materials": []}
    for o in bpy.data.objects:
        info["objects"].append({"name": o.name, "type": o.type})
    for o in meshes:
        m = o.data
        sk = [k.name for k in m.shape_keys.key_blocks[1:]] if m.shape_keys else []
        info["meshes"].append({
            "name": o.name,
            "vertices": len(m.vertices),
            "triangles": sum(len(p.vertices) - 2 for p in m.polygons),
            "materials": [s.material.name for s in o.material_slots if s.material],
            "uvLayers": [u.name for u in m.uv_layers],
            "shapeKeys": sk,
        })
    for mat in bpy.data.materials:
        tex = []
        if mat.node_tree:
            for n in mat.node_tree.nodes:
                if n.type == "TEX_IMAGE" and n.image:
                    tex.append(n.image.filepath.replace("\\", "/").split("/")[-1])
        info["materials"].append({"name": mat.name, "textures": tex})
    info["bones"] = [b.name for b in arm.data.bones] if arm else []
    return info


def lod_levels(meshes):
    """Rocketbox names its meshes <id>_<hipoly|midpoly|lowpoly>_<n>_bones[_opacity]."""
    found = {}
    for o in meshes:
        for lvl in ("hipoly", "midpoly", "lowpoly", "ultralowpoly"):
            if f"_{lvl}_" in o.name.lower():
                found.setdefault(lvl, []).append(o.name)
    return found


# --------------------------------------------------------------------------- rig

def clean_rig(arm, meshes):
    """Apply the object transforms so the armature root is identity, in metres."""
    for o in list(bpy.data.objects):
        o.animation_data_clear()
        if o.type == "EMPTY":  # "Bip01 Footsteps" in the plain FBX
            bpy.data.objects.remove(o, do_unlink=True)
    for a in list(bpy.data.actions):
        bpy.data.actions.remove(a)
    for pb in arm.pose.bones:
        pb.matrix_basis = Matrix.Identity(4)

    before = {o.name: rest_vertices(o) for o in meshes}

    for o in meshes:
        mw = o.matrix_world.copy()
        o.parent = None
        o.matrix_world = mw

    bpy.ops.object.select_all(action="DESELECT")
    for o in [arm, *meshes]:
        o.select_set(True)
    bpy.context.view_layer.objects.active = arm
    bpy.ops.object.transform_apply(location=True, rotation=True, scale=True)

    for o in meshes:
        o.parent = arm
        o.matrix_parent_inverse = Matrix.Identity(4)
        mods = [m for m in o.modifiers if m.type == "ARMATURE"]
        if not mods:
            mods = [o.modifiers.new("Armature", "ARMATURE")]
        mods[0].object = arm

    worst = 0.0
    for o in meshes:
        after = rest_vertices(o)
        worst = max(worst, float(np.abs(after - before[o.name]).max()))
    log(f"rest pose check: deformed vertices moved at most {worst:.2e} m")
    return worst


def rest_vertices(o):
    deps = bpy.context.evaluated_depsgraph_get()
    ev = o.evaluated_get(deps)
    me = ev.to_mesh()
    mw = np.array(o.matrix_world)
    co = np.empty(len(me.vertices) * 3, dtype=np.float64)
    me.vertices.foreach_get("co", co)
    ev.to_mesh_clear()
    co = co.reshape(-1, 3)
    return co @ mw[:3, :3].T + mw[:3, 3]


def rig_facts(arm, meshes):
    """Numbers to compare the rest pose across avatars."""
    b = arm.data.bones

    def head(n):
        return arm.matrix_world @ b[n].head_local

    ua, fa = head("Bip01 L UpperArm"), head("Bip01 L Forearm")
    arm_angle = math.degrees(math.atan2(ua.z - fa.z, math.hypot(fa.x - ua.x, fa.y - ua.y)))
    # The facing direction from the nose. Three rigs have no nose bone
    # (Female_Adult_16, 53 bones, no face bones; Police_Female_01 and
    # Police_Male_02, 64 bones), so there it comes from the foot to the toe.
    if "Bip01 MNose" in b:
        front, back, facing = head("Bip01 MNose"), head("Bip01 Neck"), "nose"
    else:
        front, back, facing = head("Bip01 L Toe0"), head("Bip01 L Foot"), "toe"
    pts = np.concatenate([rest_vertices(o) for o in meshes])
    return {
        "bones": len(b),
        "upperArmBelowHorizontalDeg": round(arm_angle, 1),
        "pelvisHeight": round(head("Bip01 Pelvis").z, 3),
        "height": round(float(pts[:, 2].max()), 3),
        "minZ": round(float(pts[:, 2].min()), 3),
        # Blender -Y is glTF +Z: a negative value means the face points to +Z.
        "facingFrom": facing,
        "noseForwardBlenderY": round(front.y - back.y, 3),
    }


def fix_unweighted(meshes):
    """Vertices without skin weights make the glTF exporter add a `neutral_bone`
    joint, and they would not follow the skeleton. Upstream, these are loose
    points outside any face (2 to 5 in Female_Adult_04, Female_Party_02,
    Construction_Male_07/08, Sports_Female_01): delete loose vertices, then
    give any unweighted vertex left the weights of its nearest weighted one."""
    removed = copied = 0
    for o in meshes:
        m = o.data
        bm = bmesh.new()
        bm.from_mesh(m)  # keeps the shape keys
        loose = [v for v in bm.verts if not v.link_faces]
        if loose:
            bmesh.ops.delete(bm, geom=loose, context="VERTS")
            bm.to_mesh(m)
            removed += len(loose)
        bm.free()
        weighted = [v for v in m.vertices if any(g.weight > 0 for g in v.groups)]
        bare = [v for v in m.vertices if not any(g.weight > 0 for g in v.groups)]
        if bare and weighted:
            tree = kdtree.KDTree(len(weighted))
            for i, v in enumerate(weighted):
                tree.insert(v.co, i)
            tree.balance()
            for v in bare:
                _, i, _ = tree.find(v.co)
                for g in weighted[i].groups:
                    o.vertex_groups[g.group].add([v.index], g.weight, "REPLACE")
            copied += len(bare)
    if removed or copied:
        log(f"removed {removed} loose vertices, copied weights to {copied} unweighted vertices")
    return {"looseVerticesRemoved": removed, "unweightedVerticesFixed": copied}


def limit_weights(meshes):
    worst = 0
    for o in meshes:
        m = o.data
        # Max exports two unused vertex colour layers; no material reads them.
        while m.color_attributes:
            m.color_attributes.remove(m.color_attributes[0])
        worst = max([worst, *[len(v.groups) for v in m.vertices]])
        bpy.ops.object.select_all(action="DESELECT")
        o.select_set(True)
        bpy.context.view_layer.objects.active = o
        bpy.ops.object.vertex_group_limit_total(group_select_mode="ALL", limit=4)
        bpy.ops.object.vertex_group_normalize_all(group_select_mode="ALL", lock_active=False)
    return worst


# --------------------------------------------------------------------------- materials

def load_image(path, colorspace):
    img = bpy.data.images.load(path, check_existing=True)
    img.colorspace_settings.name = colorspace
    return img


def roughness_from_specular(spec_path, name, tmpdir):
    """The specular map holds specular reflectance (mean ~0.04, like F0).
    Turn it into roughness: matte where it is dark, glossier where it is bright
    (lips, eyes, nails). Stored in G of a metallicRoughness texture. The
    exporter writes B (metalness) as 255, but the material's metallicFactor is
    0, so it is ignored."""
    out = os.path.join(tmpdir, f"{name}_roughness.png")
    src = bpy.data.images.load(spec_path)
    w, h = src.size
    px = np.empty(w * h * 4, dtype=np.float32)
    src.pixels.foreach_get(px)
    spec = px.reshape(-1, 4)[:, 0]
    rough = np.clip(0.85 - spec * 1.1, 0.3, 0.9)
    rgba = np.empty((w * h, 4), dtype=np.float32)
    rgba[:, 0] = 1.0
    rgba[:, 1] = rough
    rgba[:, 2] = 0.0
    rgba[:, 3] = 1.0
    img = bpy.data.images.new(f"{name}_roughness", w, h, alpha=False)
    img.colorspace_settings.name = "Non-Color"
    img.pixels.foreach_set(rgba.ravel())
    img.filepath_raw = out
    img.file_format = "PNG"
    img.save()
    bpy.data.images.remove(src)
    return img


MAP_KINDS = ("color", "normal", "specular")
WRINKLE = re.compile(r"wrinkle|- wr", re.I)


def map_kind(fname):
    """color, normal or specular from a texture file name (None for wrinkle maps)."""
    stem = os.path.splitext(fname)[0].lower()
    if WRINKLE.search(stem):
        return None
    for kind in ("normal", "specular", "color"):
        if f"_{kind}" in stem:
            return kind
    return None


def referenced_textures(mat):
    """The texture file names the FBX material points at (D:/temp/... paths)."""
    names = []
    if mat.node_tree:
        for n in mat.node_tree.nodes:
            if n.type == "TEX_IMAGE" and n.image:
                names.append(n.image.filepath.replace("\\", "/").split("/")[-1])
    return names


def find_textures(mat, texdir):
    """Map each of colour, normal and specular to a file in Textures/.

    First the files the FBX names (Max kept the right names, only the folder
    is wrong), then <material>_<map>.tga, then <material>_<map>_<variant>.tga
    (Military *_color_acu, Medical *_color_blue, Chef *_color_a) and the
    hair-like <material>_opacity_color.tga (glasses). Wrinkle normal maps are
    never used. Names are compared without case."""
    on_disk = {f.lower(): f for f in os.listdir(texdir)} if os.path.isdir(texdir) else {}
    found = {}
    for ref in referenced_textures(mat):
        kind = map_kind(ref)
        if kind and kind not in found and ref.lower() in on_disk:
            found[kind] = on_disk[ref.lower()]
    base = mat.name.lower()
    for kind in MAP_KINDS:
        if kind in found:
            continue
        exact = f"{base}_{kind}.tga"
        if exact in on_disk:
            found[kind] = on_disk[exact]
            continue
        pattern = re.compile(rf"^{re.escape(base)}_(opacity_)?{kind}(_[\w ]+)?\.tga$")
        matches = sorted(f for f in on_disk if pattern.match(f) and not WRINKLE.search(f))
        if matches:
            found[kind] = on_disk[matches[0]]
    return found


def rebuild_material(mat, texdir, tmpdir, alpha_mode, use_roughness):
    """<id>_body / <id>_head (and helmets, tools, ...): opaque; <id>_opacity
    (hair, lashes) and any material whose colour map is an *_opacity_color map
    (glasses): colour plus alpha. Returns what was used and what is missing."""
    base = mat.name  # e.g. f001_body
    refs = sorted(set(referenced_textures(mat)))  # read before the nodes are cleared
    files = find_textures(mat, texdir)
    transparent = base.lower().endswith("_opacity") or "opacity" in files.get("color", "").lower()
    nt = mat.node_tree
    nt.nodes.clear()
    out = nt.nodes.new("ShaderNodeOutputMaterial")
    bsdf = nt.nodes.new("ShaderNodeBsdfPrincipled")
    nt.links.new(bsdf.outputs["BSDF"], out.inputs["Surface"])
    bsdf.inputs["Base Color"].default_value = (1, 1, 1, 1)  # never tint the texture
    bsdf.inputs["Metallic"].default_value = 0.0
    bsdf.inputs["Alpha"].default_value = 1.0
    bsdf.inputs["Specular IOR Level"].default_value = 0.5  # glTF default F0 0.04
    bsdf.inputs["Emission Strength"].default_value = 0.0
    used = {}

    def tex(kind, colorspace):
        fname = files.get(kind)
        if not fname:
            return None
        node = nt.nodes.new("ShaderNodeTexImage")
        node.image = load_image(os.path.join(texdir, fname), colorspace)
        node.image.name = os.path.splitext(fname)[0]  # the glTF image name
        used[kind] = fname
        return node

    color = tex("color", "sRGB")
    if color:
        nt.links.new(color.outputs["Color"], bsdf.inputs["Base Color"])

    if transparent:
        if color:
            nt.links.new(color.outputs["Alpha"], bsdf.inputs["Alpha"])
        mat.use_backface_culling = False
        mat.surface_render_method = "BLENDED" if alpha_mode == "blend" else "DITHERED"
        if alpha_mode == "clip" and color:
            # The exporter reads a "1 - (alpha < cutoff)" graph as MASK, cutoff 0.5.
            lt = nt.nodes.new("ShaderNodeMath")
            lt.operation = "LESS_THAN"
            lt.inputs[1].default_value = 0.5
            inv = nt.nodes.new("ShaderNodeMath")
            inv.operation = "SUBTRACT"
            inv.inputs[0].default_value = 1.0
            nt.links.new(color.outputs["Alpha"], lt.inputs[0])
            nt.links.new(lt.outputs[0], inv.inputs[1])
            nt.links.new(inv.outputs[0], bsdf.inputs["Alpha"])
    else:
        mat.use_backface_culling = True
        mat.surface_render_method = "DITHERED"

    normal = tex("normal", "Non-Color")
    if normal:
        nm = nt.nodes.new("ShaderNodeNormalMap")
        nt.links.new(normal.outputs["Color"], nm.inputs["Color"])
        nt.links.new(nm.outputs["Normal"], bsdf.inputs["Normal"])
    spec = files.get("specular")
    if use_roughness and spec:
        node = nt.nodes.new("ShaderNodeTexImage")
        node.image = roughness_from_specular(os.path.join(texdir, spec), base, tmpdir)
        sep = nt.nodes.new("ShaderNodeSeparateColor")
        nt.links.new(node.outputs["Color"], sep.inputs["Color"])
        nt.links.new(sep.outputs["Green"], bsdf.inputs["Roughness"])
        used["specular"] = f"{spec} -> roughness"
    else:
        # Hair cards (no specular map) are fully rough, so they do not shine like glass.
        bsdf.inputs["Roughness"].default_value = 1.0 if transparent else 0.7

    # Hair cards carry colour and alpha only; anything else should have all three maps.
    expected = ("color",) if transparent and base.lower().endswith("_opacity") else MAP_KINDS
    missing = [k for k in expected if k not in files]
    for k in missing:
        log(f"warning: material {base} has no {k} texture")
    return {"transparent": transparent, "used": used, "missing": missing,
            "fbxReferences": refs}


# --------------------------------------------------------------------------- export

def export(path):
    os.makedirs(os.path.dirname(os.path.abspath(path)), exist_ok=True)
    have = set(bpy.ops.export_scene.gltf.get_rna_type().properties.keys())
    opts = dict(
        filepath=path,
        export_format="GLB",
        export_yup=True,
        export_apply=False,  # keep the armature modifier: it becomes the skin
        export_skins=True,
        export_influence_nb=4,
        export_all_influences=False,
        export_def_bones=False,
        export_leaf_bone=False,
        export_rest_position_armature=True,
        export_reset_pose_bones=True,
        export_morph=True,
        export_morph_normal=True,
        export_morph_tangent=False,
        export_morph_animation=False,
        export_animations=False,
        export_tangents=False,
        export_materials="EXPORT",
        export_image_format="AUTO",
        export_cameras=False,
        export_lights=False,
        export_extras=False,
    )
    bpy.ops.export_scene.gltf(**{k: v for k, v in opts.items() if k in have})


def main():
    args = parse_args()
    folder = os.path.abspath(args.input)
    texdir = os.path.join(os.path.dirname(folder), "Textures")
    tmpdir = os.path.join(os.path.dirname(os.path.abspath(args.output)), f"{args.name}.tex")
    os.makedirs(tmpdir, exist_ok=True)

    src = import_fbx(folder, args.name)
    arms = [o for o in bpy.data.objects if o.type == "ARMATURE"]
    meshes = [o for o in bpy.data.objects if o.type == "MESH"]
    if len(arms) == 1 and meshes:
        meshes, mobile_lod = select_mobile_lod(meshes)
    else:
        mobile_lod = "unavailable"
    if len(arms) != 1 or not meshes:
        raise SystemExit(f"expected one armature and some meshes, got {len(arms)} and {len(meshes)}")
    arm = arms[0]
    report = describe(arm, meshes, src)
    report["lodLevels"] = lod_levels(meshes)
    report["selectedMobileLod"] = mobile_lod
    report["importedArmatureTransform"] = {
        "location": [round(v, 4) for v in arm.location],
        "rotationDeg": [round(math.degrees(v), 2) for v in arm.rotation_euler],
        "scale": [round(v, 4) for v in arm.scale],
    }

    report["restPoseMaxError"] = clean_rig(arm, meshes)
    report["rig"] = rig_facts(arm, meshes)
    report["skinFixes"] = fix_unweighted(meshes)
    report["maxInfluencesBefore"] = limit_weights(meshes)

    report["materialTextures"] = {}
    mats = sorted({s.material for o in meshes for s in o.material_slots if s.material},
                  key=lambda m: m.name)
    for mat in mats:
        report["materialTextures"][mat.name] = rebuild_material(
            mat, texdir, tmpdir, args.alpha, not args.no_roughness)
    # build.mjs fails an avatar with a material that would render white.
    report["missingColor"] = [n for n, m in report["materialTextures"].items() if "color" in m["missing"]]
    report["missingMaps"] = {n: m["missing"] for n, m in report["materialTextures"].items() if m["missing"]}

    report["textureDownscales"] = limit_texture_resolution(2048)
    export(args.output)
    log(f"wrote {args.output}")
    if args.report:
        with open(args.report, "w") as f:
            json.dump(report, f, indent=2)


main()
