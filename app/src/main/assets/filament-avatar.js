/* Google Filament Web renderer via SceneView Web.
 * The packaged Rocketbox Female_Adult_08.glb is generated in CI from
 * Microsoft's official rigged FBX source and embedded textures.
 */
(() => {
  let activeViewer = null;
  window.loadRacterAvatar = async (modelUrl) => {
    const status = document.getElementById("avatarStatus");
    const fallback = document.getElementById("avatarFallback");
    const canvas = document.getElementById("avatarCanvas");
    if (!window.SceneView || typeof window.SceneView.modelViewer !== "function") {
      if (status) status.textContent = "Filament Web runtime unavailable. Check WebGL2 support.";
      return null;
    }
    try {
      if (activeViewer) { activeViewer.dispose(); activeViewer = null; }
      if (status) status.textContent = "Loading Rocketbox Female_Adult_08…";
      activeViewer = await window.SceneView.modelViewer(canvas, modelUrl, { studio: "dark" });
      if (fallback) fallback.classList.add("hidden");
      if (status) status.textContent = "Rocketbox Female_Adult_08 loaded";
      return activeViewer;
    } catch (error) {
      console.error("RacterAI Filament model load failed:", error);
      if (fallback) fallback.classList.remove("hidden");
      if (status) status.textContent = "Could not load Rocketbox model. Check WebGL2 and model asset.";
      return null;
    }
  };
  window.disposeRacterAvatar = () => {
    if (activeViewer) { activeViewer.dispose(); activeViewer = null; }
  };
  window.addEventListener("pagehide", () => window.disposeRacterAvatar(), { once: true });
})();
