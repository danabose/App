const MODEL_ID = "HuggingFaceTB/SmolVLM-256M-Instruct";
const TRANSFORMERS_CDN = "https://cdn.jsdelivr.net/npm/@huggingface/transformers@3/+esm";

let transformersMod = null;
let loadedProcessor = null;
let loadedModel = null;
let activeBackendLabel = "";
const fileProgressMap = new Map();

async function loadTransformers() {
  if (transformersMod) return transformersMod;
  transformersMod = await import(TRANSFORMERS_CDN);
  if (transformersMod.env) {
    transformersMod.env.allowLocalModels = false;
    transformersMod.env.useBrowserCache = true;
    if (transformersMod.env.backends?.onnx?.wasm) {
      transformersMod.env.backends.onnx.wasm.numThreads = 1;
      transformersMod.env.backends.onnx.wasm.proxy = false;
    }
  }
  return transformersMod;
}

async function detectDeviceAndDtype() {
  try {
    if (typeof navigator !== "undefined" && navigator.gpu) {
      const adapter = await navigator.gpu.requestAdapter();
      if (adapter && !adapter.isFallbackAdapter) {
        const hasF16 = adapter.features && adapter.features.has("shader-f16");
        return {
          device: "webgpu",
          dtype: {
            embed_tokens: hasF16 ? "fp16" : "fp32",
            vision_encoder: "q4",
            decoder_model_merged: "q4"
          },
          label: hasF16 ? "WebGPU q4f16" : "WebGPU q4"
        };
      }
    }
  } catch (_) {
    // Fall through to WASM q4
  }
  return {
    device: "wasm",
    dtype: {
      embed_tokens: "fp32",
      vision_encoder: "q4",
      decoder_model_merged: "q4"
    },
    label: "WASM q4"
  };
}

async function isModelCachedInChrome() {
  try {
    if (typeof caches === "undefined") return false;
    const cache = await caches.open("transformers-cache");
    const keys = await cache.keys();
    const hasModel = keys.some((req) => req.url && req.url.includes("SmolVLM-256M-Instruct") && req.url.includes(".onnx"));
    if (hasModel) return true;
    return keys.some((req) => req.url && req.url.includes("SmolVLM-256M-Instruct"));
  } catch (_) {
    return false;
  }
}

function handleProgress(info) {
  if (!info) return;
  const file = info.file || "model";
  if (typeof info.progress === "number") {
    fileProgressMap.set(file, Math.max(0, Math.min(100, info.progress)));
  } else if (info.status === "done") {
    fileProgressMap.set(file, 100);
  }
  let sum = 0;
  let count = 0;
  for (const val of fileProgressMap.values()) {
    sum += val;
    count++;
  }
  const overall = count > 0 ? sum / count : 0;
  self.postMessage({
    type: "progress",
    percent: Math.round(overall),
    file: String(file).split("/").pop() || "weights"
  });
}

function configureSingleTileProcessor(processor) {
  if (processor && processor.image_processor) {
    processor.image_processor.do_image_splitting = false;
    if (processor.image_processor.size && typeof processor.image_processor.size === "object") {
      processor.image_processor.size = { longest_edge: 384 };
    }
  }
}

async function ensureModelLoaded() {
  if (loadedProcessor && loadedModel) {
    return { processor: loadedProcessor, model: loadedModel };
  }
  const mod = await loadTransformers();
  const AutoProcessor = mod.AutoProcessor;
  const ModelClass = mod.AutoModelForImageTextToText || mod.AutoModelForVision2Seq;
  if (!AutoProcessor || !ModelClass) {
    throw new Error("Transformers.js vision-language loader unavailable");
  }

  if (!loadedProcessor) {
    loadedProcessor = await AutoProcessor.from_pretrained(MODEL_ID, {
      progress_callback: handleProgress
    });
    configureSingleTileProcessor(loadedProcessor);
  }

  const cfg = await detectDeviceAndDtype();
  try {
    activeBackendLabel = cfg.label;
    loadedModel = await ModelClass.from_pretrained(MODEL_ID, {
      device: cfg.device,
      dtype: cfg.dtype,
      progress_callback: handleProgress
    });
  } catch (err) {
    if (cfg.device === "webgpu") {
      activeBackendLabel = "WASM q4";
      loadedModel = await ModelClass.from_pretrained(MODEL_ID, {
        device: "wasm",
        dtype: {
          embed_tokens: "fp32",
          vision_encoder: "q4",
          decoder_model_merged: "q4"
        },
        progress_callback: handleProgress
      });
    } else {
      throw err;
    }
  }

  self.postMessage({ type: "ready", backend: activeBackendLabel });
  return { processor: loadedProcessor, model: loadedModel };
}

function decodeBase64ToUint8(base64) {
  const binary = atob(base64);
  const len = binary.length;
  const bytes = new Uint8Array(len);
  for (let i = 0; i < len; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  return bytes;
}

self.onmessage = async function (event) {
  const msg = event.data || {};
  try {
    if (msg.type === "checkCache") {
      const cached = await isModelCachedInChrome();
      self.postMessage({
        type: "cacheStatus",
        cached: cached,
        backend: cached ? (activeBackendLabel || "Cached q4") : ""
      });
      return;
    }

    if (msg.type === "loadModel") {
      fileProgressMap.clear();
      await ensureModelLoaded();
      return;
    }

    if (msg.type === "clearCache") {
      loadedProcessor = null;
      loadedModel = null;
      fileProgressMap.clear();
      if (typeof caches !== "undefined") {
        await caches.delete("transformers-cache");
      }
      self.postMessage({ type: "cacheStatus", cached: false, backend: "" });
      return;
    }

    if (msg.type === "analyze") {
      const requestId = msg.requestId || "";

      self.postMessage({ type: "stage", requestId: requestId, stage: "loading_model" });
      const { RawImage } = await loadTransformers();
      const { processor, model } = await ensureModelLoaded();

      self.postMessage({ type: "stage", requestId: requestId, stage: "encoding_image" });
      let image;
      if (msg.rgbBase64 && msg.width && msg.height) {
        const rgbBytes = decodeBase64ToUint8(msg.rgbBase64);
        image = new RawImage(rgbBytes, msg.width, msg.height, 3);
      } else if (msg.dataUrl) {
        image = await RawImage.fromURL(msg.dataUrl);
      } else {
        throw new Error("Missing image payload");
      }

      const messages = [
        {
          role: "user",
          content: [
            { type: "image" },
            { type: "text", text: msg.promptText }
          ]
        }
      ];

      const chatPrompt = processor.apply_chat_template(messages, {
        tokenize: false,
        add_generation_prompt: true
      });

      let inputs;
      try {
        inputs = await processor(chatPrompt, [image], { do_image_splitting: false });
      } catch (_) {
        try {
          inputs = await processor(chatPrompt, [image]);
        } catch (_2) {
          inputs = await processor(chatPrompt, image);
        }
      }

      self.postMessage({ type: "stage", requestId: requestId, stage: "generating" });
      const outputs = await model.generate({
        ...inputs,
        max_new_tokens: 64,
        do_sample: false
      });

      let generatedIds = outputs;
      const inputLen = inputs.input_ids && inputs.input_ids.dims
        ? inputs.input_ids.dims[inputs.input_ids.dims.length - 1]
        : null;
      if (typeof inputLen === "number" && typeof outputs.slice === "function") {
        generatedIds = outputs.slice(null, [inputLen, null]);
      }

      const decodedList = processor.batch_decode(generatedIds, {
        skip_special_tokens: true
      });
      const text = Array.isArray(decodedList)
        ? String(decodedList[0] || "")
        : String(decodedList || "");

      self.postMessage({
        type: "result",
        requestId: requestId,
        text: text
      });
    }
  } catch (err) {
    self.postMessage({
      type: "error",
      requestId: msg.requestId || "",
      message: err && err.message ? err.message : String(err)
    });
  }
};
