import bpy
import os
import sys
from pathlib import Path

def arg(name):
    args = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
    return args[args.index(name) + 1] if name in args else None

fbx_path = Path(arg("--fbx")).resolve()
textures_dir = Path(arg("--textures")).resolve()
output_path = Path(arg("--output")).resolve()
output_path.parent.mkdir(parents=True, exist_ok=True)

bpy.ops.object.select_all(action="SELECT")
bpy.ops.object.delete(use_global=False)
# Blender 5 FBX importer no longer accepts automatic_bone_orientation.
bpy.ops.import_scene.fbx(filepath=str(fbx_path))

# Repair FBX texture paths and pack all referenced textures into the GLB.
for image in bpy.data.images:
    if image.source != "FILE":
        continue
    try:
        current = Path(bpy.path.abspath(image.filepath))
    except Exception:
        current = Path("")
    if not current.exists():
        candidate = textures_dir / Path(image.filepath).name
        if candidate.exists():
            image.filepath = str(candidate)
            image.reload()
    try:
        image.pack()
    except Exception:
        pass

meshes = [obj for obj in bpy.context.scene.objects if obj.type == "MESH"]
armatures = [obj for obj in bpy.context.scene.objects if obj.type == "ARMATURE"]
if not meshes or not armatures:
    raise RuntimeError("Rocketbox FBX import did not produce both mesh and armature.")

shape_key_count = sum(
    len(obj.data.shape_keys.key_blocks) - 1
    for obj in meshes if obj.data.shape_keys
)
print("Rocketbox Female_Adult_08: meshes=%d armatures=%d facial_shape_keys=%d" %
      (len(meshes), len(armatures), shape_key_count))

bpy.ops.object.select_all(action="SELECT")
bpy.ops.export_scene.gltf(
    filepath=str(output_path),
    export_format="GLB",
    use_selection=False,
    export_apply=False,
    export_skins=True,
    export_morph=True,
    export_animations=True,
    export_materials="EXPORT",
    export_image_format="AUTO",
    export_cameras=False,
    export_lights=False
)
if not output_path.exists() or output_path.stat().st_size < 100000:
    raise RuntimeError("GLB export missing or unexpectedly small.")
print("Exported %s (%d bytes)" % (output_path, output_path.stat().st_size))
