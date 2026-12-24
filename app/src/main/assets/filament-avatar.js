/* Female Party 01 avatar viewer using the pinned SceneView Web API. */
(() => {
  let activeViewer = null;
  let loading = false;
  let loadGeneration = 0;

  const setStatus = (message) => {
    const status = document.getElementById("avatarStatus");
    if (status) status.textContent = message;
  };

  const nextFrame = () => new Promise(resolve => requestAnimationFrame(() => resolve()));

  const ensureCachedModel = () => new Promise((resolve, reject) => {
    if (!window.RacterNative || typeof window.RacterNative.ensureAvatarModel !== "function") {
      resolve("https://raw.githubusercontent.com/thefactnetwork72/RacterAI/main/models/character.glb");
      return;
    }
    const timeout = setTimeout(() => reject(new Error("MODEL_DOWNLOAD_TIMEOUT: Character download took too long. Check your internet connection and try again.")), 240000);
    window.onRacterAvatarModelReady = (success, message) => {
      clearTimeout(timeout);
      if (success) resolve("/assets/models/character.glb");
      else reject(new Error("MODEL_DOWNLOAD_ERROR: " + message));
    };
    window.RacterNative.ensureAvatarModel();
  });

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

  window.loadRacterAvatar = async () => {
    if (loading) return null;
    loading = true;
    const generation = ++loadGeneration;
    const fallback = document.getElementById("avatarFallback");
    const canvas = document.getElementById("avatarCanvas");
    if (fallback) fallback.classList.remove("hidden");
    setStatus("Preparing character model…");

    try {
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

      setStatus("Checking saved character model…");
      const modelPath = await ensureCachedModel();
      if (generation !== loadGeneration) return null;
      const modelUrl = new URL(modelPath, document.baseURI).href;
      setStatus("Loading Female Party 01 character model…");
      console.info("RacterAI model URL:", modelUrl, "frame:", canvas.clientWidth, canvas.clientHeight);

      if (activeViewer) {
        try { activeViewer.dispose(); } catch (error) { console.warn("Previous viewer dispose:", error); }
        activeViewer = null;
      }

      const viewer = await window.sceneview.modelViewer("avatarCanvas", modelUrl, { studio: "light" });
      if (generation !== loadGeneration) {
        viewer?.dispose?.();
        return null;
      }
      activeViewer = viewer;
      if (typeof viewer.whenReady === "function") await viewer.whenReady();
      if (typeof viewer.frameModel === "function") viewer.frameModel({ fill: 0.78 });
      else if (typeof viewer.fitToModels === "function") viewer.fitToModels(1.2);
      if (typeof viewer.setAutoRotate === "function") viewer.setAutoRotate(false);
      if (fallback) fallback.classList.add("hidden");
      setStatus("Female Party 01 loaded");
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
