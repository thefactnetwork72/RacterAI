/* Rocketbox avatar viewer using the pinned SceneView Web API. */
(() => {
  let activeViewer = null;
  let loading = false;
  let loadGeneration = 0;

  const setStatus = (message) => {
    const status = document.getElementById("avatarStatus");
    if (status) status.textContent = message;
  };

  const nextFrame = () => new Promise(resolve => requestAnimationFrame(() => resolve()));

  const hasWebGL2 = () => {
    try {
      const probe = document.createElement("canvas");
      const gl = probe.getContext("webgl2", { alpha: true, antialias: true });
      if (!gl) return false;
      const debug = gl.getExtension("WEBGL_debug_renderer_info");
      const renderer = debug ? gl.getParameter(debug.UNMASKED_RENDERER_WEBGL) : gl.getParameter(gl.RENDERER);
      console.info("RacterAI WebGL2 ready:", renderer);
      gl.getExtension("WEBGL_lose_context")?.loseContext();
      return true;
    } catch (error) {
      console.error("RacterAI WebGL2 check failed:", error);
      return false;
    }
  };

  window.loadRacterAvatar = async (modelPath) => {
    if (loading) return null;
    loading = true;
    const generation = ++loadGeneration;
    const fallback = document.getElementById("avatarFallback");
    const canvas = document.getElementById("avatarCanvas");
    if (fallback) fallback.classList.remove("hidden");
    setStatus("Preparing 3D character…");

    try {
      // Wait until the Video page is visible and the 9:16 canvas has real dimensions.
      await nextFrame();
      await nextFrame();
      if (!canvas || canvas.clientWidth < 10 || canvas.clientHeight < 10) {
        throw new Error("CANVAS_SIZE_ERROR: 9:16 character frame has no usable size.");
      }
      if (!hasWebGL2()) {
        throw new Error("WEBGL2_UNSUPPORTED: Android System WebView/Chrome WebGL2 is unavailable. Update Android System WebView and Chrome.");
      }
      if (!window.sceneview || typeof window.sceneview.modelViewer !== "function") {
        throw new Error("SCENEVIEW_RUNTIME_MISSING: SceneView Web 4.82.1 did not load. Check internet access and CDN connectivity.");
      }

      const modelUrl = new URL(modelPath, document.baseURI).href;
      setStatus("Loading Rocketbox character model…");
      console.info("RacterAI model URL:", modelUrl, "frame:", canvas.clientWidth, canvas.clientHeight);

      if (activeViewer) {
        try { activeViewer.dispose(); } catch (error) { console.warn("Previous viewer dispose:", error); }
        activeViewer = null;
      }

      // Load from the APK asset URL directly; avoid copying the 47 MB GLB into a Blob.
      const viewer = await window.sceneview.modelViewer("avatarCanvas", modelUrl);
      if (generation !== loadGeneration) {
        viewer?.dispose?.();
        return null;
      }
      activeViewer = viewer;

      // Explicitly fit the imported model to the camera; this prevents an off-screen
      // or unusually scaled FBX conversion from appearing as an empty black canvas.
      if (typeof viewer.fitToModels === "function") viewer.fitToModels(1.2);
      if (typeof viewer.setAutoRotate === "function") viewer.setAutoRotate(false);

      if (fallback) fallback.classList.add("hidden");
      setStatus("Rocketbox Female Adult 08 loaded");
      console.info("RacterAI avatar rendered successfully.");
      return viewer;
    } catch (error) {
      console.error("RacterAI avatar diagnostic:", error);
      if (fallback) fallback.classList.remove("hidden");
      setStatus(error && error.message ? error.message : "AVATAR_RENDER_ERROR: " + String(error));
      return null;
    } finally {
      loading = false;
    }
  };

  window.disposeRacterAvatar = () => {
    loadGeneration++;
    loading = false;
    if (activeViewer) {
      try { activeViewer.dispose(); } catch (error) { console.warn(error); }
      activeViewer = null;
    }
  };
  window.addEventListener("pagehide", window.disposeRacterAvatar);
})();
