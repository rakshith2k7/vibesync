const DEFAULT_LOCAL_URL = "http://localhost:8080";
const STORAGE_KEYS = {
  webAppUrl: "vibesync_web_app_url",
  netlifyUrl: "vibesync_netlify_url",
  language: "vibesync_preferred_lang"
};

let currentWebAppUrl = DEFAULT_LOCAL_URL;

function normalizeUrl(url) {
  const trimmed = (url || "").trim().replace(/\/+$/, "");
  if (!trimmed) return DEFAULT_LOCAL_URL;
  if (!/^https?:\/\//i.test(trimmed)) return "https://" + trimmed;
  return trimmed;
}

function suggestMoodFromUrl(url, title) {
  const text = ((url || "") + " " + (title || "")).toLowerCase();
  if (
    text.includes("github") ||
    text.includes("stackoverflow") ||
    text.includes("leetcode") ||
    text.includes("docs") ||
    text.includes("coursera") ||
    text.includes("localhost")
  ) {
    return "focus";
  }
  if (text.includes("exam") || text.includes("vtu") || text.includes("portal") || text.includes("deadline")) {
    return "stressed";
  }
  if (text.includes("strava") || text.includes("workout") || text.includes("gym") || text.includes("fitness")) {
    return "energetic";
  }
  if (text.includes("maps") || text.includes("highway") || text.includes("drive") || text.includes("midnight")) {
    return "drive";
  }
  if (text.includes("love") || text.includes("valentine") || text.includes("date")) {
    return "romantic";
  }
  if (text.includes("sad") || text.includes("heartbreak")) {
    return "sad";
  }
  if (text.includes("instagram") || text.includes("netflix") || text.includes("spotify")) {
    return "happy";
  }
  if (text.includes("youtube") || text.includes("lofi") || text.includes("rain")) {
    return "chill";
  }
  return "happy";
}

function readStorage(keys, cb) {
  if (typeof chrome !== "undefined" && chrome.storage && chrome.storage.local) {
    chrome.storage.local.get(keys, cb);
  } else {
    const out = {};
    keys.forEach((k) => {
      const val = localStorage.getItem(k);
      if (val !== null) out[k] = val;
    });
    cb(out);
  }
}

function writeStorage(obj) {
  if (typeof chrome !== "undefined" && chrome.storage && chrome.storage.local) {
    chrome.storage.local.set(obj);
  } else {
    Object.entries(obj).forEach(([k, v]) => localStorage.setItem(k, v));
  }
}

function flashSaved() {
  const el = document.getElementById("saveStatus");
  el.classList.add("visible");
  clearTimeout(flashSaved._timer);
  flashSaved._timer = setTimeout(() => el.classList.remove("visible"), 1400);
}

function syncToggleUI(url) {
  const isLocal = url.startsWith("http://localhost") || url.startsWith("http://127.0.0.1");
  document.getElementById("presetLocalBtn").classList.toggle("active", isLocal);
  document.getElementById("presetNetlifyBtn").classList.toggle("active", !isLocal);
}

function setWebAppUrl(rawUrl, persist = true) {
  const clean = normalizeUrl(rawUrl);
  currentWebAppUrl = clean;
  const input = document.getElementById("webAppUrlInput");
  if (input.value.trim() !== clean) {
    input.value = clean;
  }
  syncToggleUI(clean);
  if (persist) {
    const toSave = { [STORAGE_KEYS.webAppUrl]: clean };
    if (!clean.startsWith("http://localhost") && !clean.startsWith("http://127.0.0.1")) {
      toSave[STORAGE_KEYS.netlifyUrl] = clean;
    }
    writeStorage(toSave);
    flashSaved();
  }
}

readStorage([STORAGE_KEYS.webAppUrl, STORAGE_KEYS.netlifyUrl, STORAGE_KEYS.language], (saved) => {
  const initialUrl = saved[STORAGE_KEYS.webAppUrl] || DEFAULT_LOCAL_URL;
  setWebAppUrl(initialUrl, false);
  if (saved[STORAGE_KEYS.language]) {
    document.getElementById("langSelect").value = saved[STORAGE_KEYS.language];
  }
});

if (typeof chrome !== "undefined" && chrome.tabs && chrome.tabs.query) {
  chrome.tabs.query({ active: true, currentWindow: true }, (tabs) => {
    const tab = (tabs && tabs[0]) || {};
    const mood = suggestMoodFromUrl(tab.url, tab.title);
    document.getElementById("moodSelect").value = mood;
    document.getElementById("tabBadge").textContent = `Tab detected → Suggested mood: ${mood.toUpperCase()}`;
  });
} else {
  document.getElementById("tabBadge").textContent = "Ready → Select mood & target URL";
}

document.getElementById("presetLocalBtn").addEventListener("click", () => {
  setWebAppUrl(DEFAULT_LOCAL_URL, true);
});

document.getElementById("presetNetlifyBtn").addEventListener("click", () => {
  readStorage([STORAGE_KEYS.netlifyUrl], (saved) => {
    const netlifyUrl = saved[STORAGE_KEYS.netlifyUrl];
    if (netlifyUrl) {
      setWebAppUrl(netlifyUrl, true);
    } else {
      const input = document.getElementById("webAppUrlInput");
      input.value = "";
      input.focus();
      syncToggleUI("https://netlify.app");
    }
  });
});

document.getElementById("webAppUrlInput").addEventListener("change", (e) => {
  setWebAppUrl(e.target.value, true);
});

document.getElementById("langSelect").addEventListener("change", (e) => {
  writeStorage({ [STORAGE_KEYS.language]: e.target.value });
});

document.getElementById("launchBtn").addEventListener("click", () => {
  const inputVal = document.getElementById("webAppUrlInput").value.trim();
  const baseUrl = normalizeUrl(inputVal || currentWebAppUrl);
  setWebAppUrl(baseUrl, true);

  const mood = document.getElementById("moodSelect").value;
  const lang = document.getElementById("langSelect").value;
  const targetUrl = `${baseUrl}/?mood=${encodeURIComponent(mood)}&lang=${encodeURIComponent(lang)}`;

  if (typeof chrome !== "undefined" && chrome.tabs && chrome.tabs.create) {
    chrome.tabs.create({ url: targetUrl });
  } else {
    window.open(targetUrl, "_blank", "noopener");
  }
});

document.getElementById("spotifyBtn").addEventListener("click", () => {
  const mood = document.getElementById("moodSelect").value;
  const lang = document.getElementById("langSelect").value;
  const spotifyUrl = `https://open.spotify.com/search/${encodeURIComponent(lang + " " + mood + " songs")}`;
  if (typeof chrome !== "undefined" && chrome.tabs && chrome.tabs.create) {
    chrome.tabs.create({ url: spotifyUrl });
  } else {
    window.open(spotifyUrl, "_blank", "noopener");
  }
});
