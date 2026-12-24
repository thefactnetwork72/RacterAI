/* Google Filament Web renderer via SceneView Web (GLB/glTF).
 * Supply a rigged GLB URL using loadRacterAvatar(url). GLB skinning and
 * animation clips are handled by the Filament-backed viewer.
 */
(() => {
  let activeViewer = null;
  window.loadRacterAvatar = async (modelUrl) => {
    const status = document.getElementById("avatarStatus");
    const fallback = document.getElementById("avatarFallback");
    const canvas = document.getElementById("avatarCanvas");
    if (!window.SceneView || typeof window.SceneView.modelViewer !== "function") {
      if (status) status.textContent = "Filament Web runtime is unavailable on this device.";
      return null;
    }
    if (!modelUrl) {
      if (status) status.textContent = "Waiting for a rigged GLB character model.";
      return null;
    }
    try {
      if (activeViewer) { activeViewer.dispose(); activeViewer = null; }
      if (status) status.textContent = "Loading 3D character…";
      activeViewer = await window.SceneView.modelViewer(canvas, modelUrl, { studio: "dark" });
      if (typeof activeViewer.whenReady === "function") await activeViewer.whenReady();
      if (fallback) fallback.classList.add("hidden");
      if (typeof activeViewer.setRenderMode === "function") activeViewer.setRenderMode("onDemand");
      if (typeof activeViewer.frameModel === "function") activeViewer.frameModel({ fill: 0.72 });
      const clips = typeof activeViewer.getAnimationNames === "function" ? activeViewer.getAnimationNames() : [];
      if (clips && clips.length && typeof activeViewer.playAnimation === "function") activeViewer.playAnimation(clips[0]);
      if (status) status.textContent = clips && clips.length ? "3D character ready · animation playing" : "3D character ready";
      return activeViewer;
    } catch (error) {
      console.error("RacterAI Filament viewer:", error);
      if (fallback) fallback.classList.remove("hidden");
      if (status) status.textContent = "Could not load character. Check GLB URL and WebGL2 support.";
      return null;
    }
  };
  window.playRacterAnimation = (name) => {
    if (activeViewer && typeof activeViewer.playAnimation === "function") activeViewer.playAnimation(name);
  };
  window.disposeRacterAvatar = () => {
    if (activeViewer) { activeViewer.dispose(); activeViewer = null; }
  };
})();
