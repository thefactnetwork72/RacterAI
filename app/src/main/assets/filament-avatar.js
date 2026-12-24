/* Google Filament Web renderer via SceneView.
 * Validates WebGL2 and the packaged GLB before creating the viewer.
 */
(() => {
  let activeViewer = null;
  let loading = false;

  const setStatus = (message) => {
    const status = document.getElementById("avatarStatus");
    if (status) status.textContent = message;
  };

  const hasWebGL2 = () => {
    try {
      const probe = document.createElement("canvas");
      const gl = probe.getContext("webgl2", { alpha: true, antialias: true });
      if (!gl) return false;
      const renderer = gl.getParameter(gl.RENDERER);
      const vendor = gl.getParameter(gl.VENDOR);
      const debug = gl.getExtension("WEBGL_debug_renderer_info");
      const details = debug ? gl.getParameter(debug.UNMASKED_RENDERER_WEBGL) : renderer;
      console.info("RacterAI WebGL2 ready:", vendor, details);
      gl.getExtension("WEBGL_lose_context")?.loseContext();
      return true;
    } catch (error) {
      console.error("RacterAI WebGL2 check failed:", error);
      return false;
    }
  };

  window.loadRacterAvatar = async (modelPath) => {
    const fallback = document.getElementById("avatarFallback");
    const canvas = document.getElementById("avatarCanvas");
    if (loading) return null;
    loading = true;
    if (fallback) fallback.classList.remove("hidden");

    try {
      if (!hasWebGL2()) {
        throw new Error("WEBGL2_UNSUPPORTED: Android System WebView/Chrome WebGL2 is unavailable. Update Android System WebView and Chrome, then restart the app.");
      }
      if (!window.SceneView || typeof window.SceneView.modelViewer !== "function") {
        throw new Error("FILAMENT_RUNTIME_MISSING: SceneView/Filament JavaScript did not load. Check internet access and CDN connectivity.");
      }
      if (!canvas || canvas.clientWidth === 0 || canvas.clientHeight === 0) {
        throw new Error("CANVAS_NOT_READY: 3D canvas has no visible size.");
      }

      const modelUrl = new URL(modelPath, document.baseURI).href;
      setStatus("Checking character model asset…");
      const response = await fetch(modelUrl, { cache: "no-store" });
      if (!response.ok) {
        throw new Error("MODEL_ASSET_HTTP_" + response.status + ": " + modelUrl);
      }
      const bytes = await response.arrayBuffer();
      if (bytes.byteLength < 20) {
        throw new Error("MODEL_ASSET_TOO_SMALL: character.glb is empty or incomplete (" + bytes.byteLength + " bytes).");
      }
      const view = new DataView(bytes);
      const magic = view.getUint32(0, true);
      const version = view.getUint32(4, true);
      const declaredLength = view.getUint32(8, true);
      if (magic !== 0x46546c67) {
        throw new Error("MODEL_NOT_GLB: character.glb does not start with the glTF binary header.");
      }
      if (version !== 2 || declaredLength > bytes.byteLength || declaredLength < 20) {
        throw new Error("MODEL_GLB_INVALID: GLB version/length mismatch. version=" + version + ", declared=" + declaredLength + ", actual=" + bytes.byteLength);
      }
      console.info("RacterAI GLB asset verified:", bytes.byteLength, "bytes");
      const modelBlobUrl = URL.createObjectURL(new Blob([bytes], { type: "model/gltf-binary" }));

      if (activeViewer) {
        activeViewer.dispose();
        activeViewer = null;
      }
      setStatus("Loading 3D character with Google Filament…");
      try {
        activeViewer = await window.SceneView.modelViewer(canvas, modelBlobUrl, { studio: "dark" });
      } finally {
        URL.revokeObjectURL(modelBlobUrl);
      }
      if (fallback) fallback.classList.add("hidden");
      setStatus("Rocketbox Female Adult 08 loaded");
      return activeViewer;
    } catch (error) {
      console.error("RacterAI avatar diagnostic:", error);
      if (fallback) fallback.classList.remove("hidden");
      setStatus(error && error.message ? error.message : "UNKNOWN_AVATAR_ERROR: " + String(error));
      return null;
    } finally {
      loading = false;
    }
  };

  window.disposeRacterAvatar = () => {
    if (activeViewer) {
      try { activeViewer.dispose(); } catch (error) { console.warn(error); }
      activeViewer = null;
    }
  };
  window.addEventListener("pagehide", window.disposeRacterAvatar);
})();