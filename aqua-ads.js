(function () {
  "use strict";

  const ADS_PREFS_KEY = "aqua_web_ads_prefs_v1";
  const ADS_CONFIG_KEY = "aqua_web_ads_config_v1";
  const CLIENT_ID_RE = /^ca-pub-\d{16}$/;
  const SLOT_ID_RE = /^\d{10}$/;

  let scriptInjectedForClient = "";
  let slotPushedKey = "";

  function safeParseJson(raw, fallback) {
    try {
      const parsed = JSON.parse(raw || "null");
      return parsed == null ? fallback : parsed;
    } catch (_) {
      return fallback;
    }
  }

  function isAndroidPortalRuntime() {
    return Boolean(
      window.AquaAndroidPortal &&
      typeof window.AquaAndroidPortal === "object"
    ) || window.location.protocol === "file:";
  }

  function isWebHttpsContext() {
    return window.location.protocol === "https:" && !isAndroidPortalRuntime();
  }

  function getAgeTierParam() {
    try {
      return (new URLSearchParams(window.location.search).get("ageTier") || "").trim();
    } catch (_) {
      return "";
    }
  }

  function loadAdPrefs() {
    const saved = safeParseJson(localStorage.getItem(ADS_PREFS_KEY), {});
    return {
      adsEnabled: typeof saved.adsEnabled === "boolean" ? saved.adsEnabled : true,
      nonPersonalizedOnly: typeof saved.nonPersonalizedOnly === "boolean" ? saved.nonPersonalizedOnly : false
    };
  }

  function saveAdPrefs(prefs) {
    localStorage.setItem(ADS_PREFS_KEY, JSON.stringify({
      adsEnabled: Boolean(prefs.adsEnabled),
      nonPersonalizedOnly: Boolean(prefs.nonPersonalizedOnly)
    }));
  }

  function readMetaContent(name) {
    const el = document.querySelector('meta[name="' + name + '"]');
    return el ? String(el.getAttribute("content") || "").trim() : "";
  }

  function resolveAdSenseConfig() {
    const params = new URLSearchParams(window.location.search);
    const saved = safeParseJson(localStorage.getItem(ADS_CONFIG_KEY), {});
    const metaClient = readMetaContent("google-adsense-account");
    const metaSlot = readMetaContent("aqua-adsense-slot");
    const paramClient = (params.get("adClient") || "").trim();
    const paramSlot = (params.get("adSlot") || "").trim();
    const storedClient = String(saved.clientId || "").trim();
    const storedSlot = String(saved.slotId || "").trim();

    const rawClient = CLIENT_ID_RE.test(paramClient)
      ? paramClient
      : CLIENT_ID_RE.test(metaClient)
        ? metaClient
        : CLIENT_ID_RE.test(storedClient)
          ? storedClient
          : "";

    const rawSlot = SLOT_ID_RE.test(paramSlot)
      ? paramSlot
      : SLOT_ID_RE.test(metaSlot)
        ? metaSlot
        : SLOT_ID_RE.test(storedSlot)
          ? storedSlot
          : "";

    return {
      clientId: rawClient,
      slotId: rawSlot,
      fromMeta: CLIENT_ID_RE.test(metaClient)
    };
  }

  function resolvePolicy() {
    const ageTier = getAgeTierParam();
    const prefs = loadAdPrefs();
    if (ageTier === "under_13_blocked") {
      return {
        eligible: false,
        lockedReason: "under_13",
        nonPersonalizedOnly: true,
        label: "Blocked (<13 COPPA Gate)"
      };
    }
    if (!prefs.adsEnabled) {
      return {
        eligible: false,
        lockedReason: "disabled",
        nonPersonalizedOnly: true,
        label: "Website Ads Disabled"
      };
    }
    if (ageTier === "teen_13_17") {
      return {
        eligible: true,
        lockedReason: "teen_npa",
        nonPersonalizedOnly: true,
        label: "Teen Safe • Non-Personalized (NPA)"
      };
    }
    return {
      eligible: true,
      lockedReason: "",
      nonPersonalizedOnly: prefs.nonPersonalizedOnly,
      label: prefs.nonPersonalizedOnly ? "Non-Personalized Ads (npa=1)" : "Standard AdSense Ads"
    };
  }

  function ensureStyles() {
    if (document.getElementById("aquaWebAdsStyles")) return;
    const style = document.createElement("style");
    style.id = "aquaWebAdsStyles";
    style.textContent = [
      ".aqua-web-ads-wrap{margin:18px 0 6px;background:var(--surface,rgba(11,25,44,0.88));border:1px solid var(--border,rgba(56,189,248,0.22));border-radius:18px;padding:16px 18px;}",
      ".aqua-web-ads-head{display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:10px;}",
      ".aqua-web-ads-controls{display:flex;flex-wrap:wrap;align-items:center;gap:8px;}",
      ".aqua-web-ads-pill{font-family:'JetBrains Mono',monospace;font-size:0.72rem;font-weight:700;padding:4px 10px;border-radius:999px;background:rgba(34,211,238,0.12);border:1px solid rgba(34,211,238,0.38);color:var(--cyan);}",
      ".aqua-web-ads-pill.is-muted{color:var(--muted);background:var(--surface-elevated);border-color:var(--border);}",
      ".aqua-web-ads-config{margin-top:12px;padding-top:12px;border-top:1px solid var(--border);display:none;}",
      ".aqua-web-ads-config.open{display:block;}",
      ".aqua-web-ads-form{display:flex;flex-wrap:wrap;gap:8px;margin-top:8px;}",
      ".aqua-web-ads-input{flex:1;min-width:190px;padding:9px 12px;border-radius:10px;border:1px solid var(--border);background:var(--code-bg,rgba(3,11,22,0.72));color:var(--text);font-family:'JetBrains Mono',monospace;font-size:0.82rem;}",
      ".aqua-ad-slot-card{margin-top:12px;padding:10px 12px;border-radius:14px;background:var(--surface-elevated,rgba(16,36,62,0.92));border:1px solid var(--border);display:none;}",
      ".aqua-ad-slot-meta{display:flex;justify-content:space-between;align-items:center;gap:8px;margin-bottom:6px;font-family:'JetBrains Mono',monospace;font-size:0.68rem;color:var(--muted);}"
    ].join("");
    document.head.appendChild(style);
  }

  function injectAdSenseScript(clientId) {
    if (!CLIENT_ID_RE.test(clientId)) return;
    if (scriptInjectedForClient === clientId) return;
    const existing = document.querySelector('script[src*="adsbygoogle.js?client=' + clientId + '"]');
    if (existing) {
      scriptInjectedForClient = clientId;
      return;
    }
    scriptInjectedForClient = clientId;
    const script = document.createElement("script");
    script.async = true;
    script.src = "https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js?client=" + encodeURIComponent(clientId);
    script.crossOrigin = "anonymous";
    document.head.appendChild(script);
  }

  function buildUi(mount) {
    mount.innerHTML = "";
    const wrap = document.createElement("section");
    wrap.className = "aqua-web-ads-wrap";
    wrap.setAttribute("aria-label", "Website Ad Privacy & Google AdSense");

    const head = document.createElement("div");
    head.className = "aqua-web-ads-head";

    const info = document.createElement("div");
    const title = document.createElement("strong");
    title.style.cssText = "display:block;font-size:0.94rem;color:var(--text);";
    title.textContent = "Website Ad Privacy & Google AdSense";
    const sub = document.createElement("span");
    sub.id = "aquaWebAdsSubtitle";
    sub.style.cssText = "font-size:0.81rem;color:var(--muted);";
    info.appendChild(title);
    info.appendChild(sub);

    const controls = document.createElement("div");
    controls.className = "aqua-web-ads-controls";

    const statusPill = document.createElement("span");
    statusPill.id = "aquaWebAdsStatusPill";
    statusPill.className = "aqua-web-ads-pill";

    const toggleAdsBtn = document.createElement("button");
    toggleAdsBtn.type = "button";
    toggleAdsBtn.id = "aquaWebAdsToggleBtn";
    toggleAdsBtn.className = "icon-btn";

    const toggleNpaBtn = document.createElement("button");
    toggleNpaBtn.type = "button";
    toggleNpaBtn.id = "aquaWebAdsNpaBtn";
    toggleNpaBtn.className = "icon-btn";

    const configBtn = document.createElement("button");
    configBtn.type = "button";
    configBtn.id = "aquaWebAdsConfigBtn";
    configBtn.className = "icon-btn";
    configBtn.textContent = "AdSense Setup";

    controls.appendChild(statusPill);
    controls.appendChild(toggleAdsBtn);
    controls.appendChild(toggleNpaBtn);
    controls.appendChild(configBtn);

    head.appendChild(info);
    head.appendChild(controls);
    wrap.appendChild(head);

    const configPanel = document.createElement("div");
    configPanel.id = "aquaWebAdsConfigPanel";
    configPanel.className = "aqua-web-ads-config";

    const configHint = document.createElement("p");
    configHint.style.cssText = "margin:0;font-size:0.82rem;color:var(--muted);";
    configHint.textContent = "Enter your Google AdSense Publisher ID (ca-pub-16digits) and optional 10-digit Display Ad Slot ID, or set ADSENSE_CLIENT_ID and ADSENSE_SLOT_ID in GitHub repository variables for live HTTPS deployment.";

    const formRow = document.createElement("div");
    formRow.className = "aqua-web-ads-form";

    const clientInput = document.createElement("input");
    clientInput.type = "text";
    clientInput.id = "aquaAdSenseClientInput";
    clientInput.className = "aqua-web-ads-input";
    clientInput.placeholder = "ca-pub-XXXXXXXXXXXXXXXX";

    const slotInput = document.createElement("input");
    slotInput.type = "text";
    slotInput.id = "aquaAdSenseSlotInput";
    slotInput.className = "aqua-web-ads-input";
    slotInput.placeholder = "Optional 10-digit Ad Slot ID";

    const saveCfgBtn = document.createElement("button");
    saveCfgBtn.type = "button";
    saveCfgBtn.id = "aquaAdSenseSaveBtn";
    saveCfgBtn.className = "icon-btn";
    saveCfgBtn.style.cssText = "border-color:var(--cyan);color:var(--cyan);";
    saveCfgBtn.textContent = "Save Config";

    const clearCfgBtn = document.createElement("button");
    clearCfgBtn.type = "button";
    clearCfgBtn.id = "aquaAdSenseClearBtn";
    clearCfgBtn.className = "icon-btn";
    clearCfgBtn.textContent = "Clear";

    formRow.appendChild(clientInput);
    formRow.appendChild(slotInput);
    formRow.appendChild(saveCfgBtn);
    formRow.appendChild(clearCfgBtn);

    const cfgMsg = document.createElement("div");
    cfgMsg.id = "aquaAdSenseCfgMsg";
    cfgMsg.style.cssText = "margin-top:8px;font-size:0.8rem;color:var(--teal);";

    configPanel.appendChild(configHint);
    configPanel.appendChild(formRow);
    configPanel.appendChild(cfgMsg);
    wrap.appendChild(configPanel);

    const slotCard = document.createElement("div");
    slotCard.id = "aquaAdSlotCard";
    slotCard.className = "aqua-ad-slot-card";

    const slotMeta = document.createElement("div");
    slotMeta.className = "aqua-ad-slot-meta";
    const spLabel = document.createElement("span");
    spLabel.textContent = "SPONSORED AD • GOOGLE ADSENSE";
    const spPolicy = document.createElement("span");
    spPolicy.id = "aquaAdSlotPolicyLabel";
    slotMeta.appendChild(spLabel);
    slotMeta.appendChild(spPolicy);

    const slotHost = document.createElement("div");
    slotHost.id = "aquaAdSenseInsHost";

    slotCard.appendChild(slotMeta);
    slotCard.appendChild(slotHost);
    wrap.appendChild(slotCard);

    mount.appendChild(wrap);

    toggleAdsBtn.addEventListener("click", () => {
      const prefs = loadAdPrefs();
      prefs.adsEnabled = !prefs.adsEnabled;
      saveAdPrefs(prefs);
      renderWebsiteAds();
    });

    toggleNpaBtn.addEventListener("click", () => {
      const prefs = loadAdPrefs();
      prefs.nonPersonalizedOnly = !prefs.nonPersonalizedOnly;
      saveAdPrefs(prefs);
      renderWebsiteAds();
    });

    configBtn.addEventListener("click", () => {
      configPanel.classList.toggle("open");
    });

    saveCfgBtn.addEventListener("click", () => {
      const cVal = clientInput.value.trim();
      const sVal = slotInput.value.trim();
      if (!CLIENT_ID_RE.test(cVal)) {
        cfgMsg.textContent = "Enter a valid AdSense Publisher ID (ca-pub- followed by 16 digits).";
        return;
      }
      if (sVal && !SLOT_ID_RE.test(sVal)) {
        cfgMsg.textContent = "Ad Slot ID must be 10 digits (or leave blank for Auto Ads).";
        return;
      }
      localStorage.setItem(ADS_CONFIG_KEY, JSON.stringify({ clientId: cVal, slotId: sVal }));
      cfgMsg.textContent = "AdSense configuration saved in this browser.";
      slotPushedKey = "";
      renderWebsiteAds();
    });

    clearCfgBtn.addEventListener("click", () => {
      localStorage.removeItem(ADS_CONFIG_KEY);
      clientInput.value = "";
      slotInput.value = "";
      cfgMsg.textContent = "Local AdSense override cleared.";
      slotPushedKey = "";
      renderWebsiteAds();
    });
  }

  function renderWebsiteAds() {
    const mount = document.getElementById("aquaWebsiteAdMount");
    if (!mount) return;
    ensureStyles();
    if (!mount.hasChildNodes()) {
      buildUi(mount);
    }

    const prefs = loadAdPrefs();
    const policy = resolvePolicy();
    const cfg = resolveAdSenseConfig();
    const isAndroid = isAndroidPortalRuntime();
    const isHttps = isWebHttpsContext();

    const subEl = document.getElementById("aquaWebAdsSubtitle");
    const pillEl = document.getElementById("aquaWebAdsStatusPill");
    const toggleAdsBtn = document.getElementById("aquaWebAdsToggleBtn");
    const toggleNpaBtn = document.getElementById("aquaWebAdsNpaBtn");
    const configBtn = document.getElementById("aquaWebAdsConfigBtn");
    const slotCard = document.getElementById("aquaAdSlotCard");
    const slotHost = document.getElementById("aquaAdSenseInsHost");
    const spPolicy = document.getElementById("aquaAdSlotPolicyLabel");
    const clientInput = document.getElementById("aquaAdSenseClientInput");
    const slotInput = document.getElementById("aquaAdSenseSlotInput");

    if (clientInput && !clientInput.value && cfg.clientId) clientInput.value = cfg.clientId;
    if (slotInput && !slotInput.value && cfg.slotId) slotInput.value = cfg.slotId;

    const lockedUnder13 = policy.lockedReason === "under_13";
    const lockedTeen = policy.lockedReason === "teen_npa";

    if (toggleAdsBtn) {
      toggleAdsBtn.textContent = prefs.adsEnabled ? "Website Ads: On" : "Website Ads: Off";
      toggleAdsBtn.disabled = lockedUnder13 || isAndroid;
      toggleAdsBtn.style.display = isAndroid ? "none" : "inline-flex";
    }
    if (toggleNpaBtn) {
      toggleNpaBtn.textContent = policy.nonPersonalizedOnly ? "NPA (npa=1): On" : "NPA (npa=1): Off";
      toggleNpaBtn.disabled = lockedUnder13 || lockedTeen || isAndroid;
      toggleNpaBtn.style.display = isAndroid ? "none" : "inline-flex";
    }
    if (configBtn) {
      configBtn.style.display = isAndroid ? "none" : "inline-flex";
    }

    if (isAndroid) {
      if (pillEl) {
        pillEl.textContent = "Native AdMob Active in App";
        pillEl.className = "aqua-web-ads-pill is-muted";
      }
      if (subEl) {
        subEl.textContent = "Inside the Aqua AI Android app, ads are managed natively via Google AdMob in Settings -> AdMob Ads & Privacy.";
      }
      if (slotCard) slotCard.style.display = "none";
      return;
    }

    if (!policy.eligible) {
      window.adsbygoogle = window.adsbygoogle || [];
      window.adsbygoogle.pauseAdRequests = 1;
      window.adsbygoogle.requestNonPersonalizedAds = 1;
      if (pillEl) {
        pillEl.textContent = policy.label;
        pillEl.className = "aqua-web-ads-pill is-muted";
      }
      if (subEl) {
        subEl.textContent = lockedUnder13
          ? "Advertising is completely blocked for under-13 profiles (COPPA guardrail)."
          : "Website ads are paused by your browser privacy preference.";
      }
      if (slotCard) slotCard.style.display = "none";
      if (slotHost) slotHost.innerHTML = "";
      return;
    }

    if (!cfg.clientId) {
      if (pillEl) {
        pillEl.textContent = "AdSense Pending Publisher ID";
        pillEl.className = "aqua-web-ads-pill is-muted";
      }
      if (subEl) {
        subEl.textContent = "Configure ADSENSE_CLIENT_ID (ca-pub-...) in GitHub variables or AdSense Setup to serve live web ads (zero fake placeholders).";
      }
      if (slotCard) slotCard.style.display = "none";
      if (slotHost) slotHost.innerHTML = "";
      return;
    }

    if (!isHttps) {
      if (pillEl) {
        pillEl.textContent = "HTTPS Required for AdSense";
        pillEl.className = "aqua-web-ads-pill is-muted";
      }
      if (subEl) {
        subEl.textContent = "AdSense scripts load exclusively over HTTPS (open https://sras756.github.io/Aqua-ai/).";
      }
      if (slotCard) slotCard.style.display = "none";
      return;
    }

    if (pillEl) {
      pillEl.textContent = policy.label;
      pillEl.className = "aqua-web-ads-pill";
    }
    if (subEl) {
      subEl.textContent = cfg.slotId
        ? ("Google AdSense connected (" + cfg.clientId + ").")
        : ("Google AdSense Auto Ads connected (" + cfg.clientId + "). Add a 10-digit Slot ID for an inline display unit.");
    }
    if (spPolicy) spPolicy.textContent = policy.label;

    window.adsbygoogle = window.adsbygoogle || [];
    window.adsbygoogle.pauseAdRequests = 0;
    window.adsbygoogle.requestNonPersonalizedAds = policy.nonPersonalizedOnly ? 1 : 0;
    injectAdSenseScript(cfg.clientId);

    if (!cfg.slotId) {
      if (slotCard) slotCard.style.display = "none";
      return;
    }

    const pushKey = cfg.clientId + "|" + cfg.slotId + "|" + (policy.nonPersonalizedOnly ? "npa" : "std");
    if (slotCard) slotCard.style.display = "block";
    if (slotHost && slotPushedKey !== pushKey) {
      slotPushedKey = pushKey;
      slotHost.innerHTML = "";

      const ins = document.createElement("ins");
      ins.className = "adsbygoogle";
      ins.style.display = "block";
      ins.setAttribute("data-ad-client", cfg.clientId);
      ins.setAttribute("data-ad-slot", cfg.slotId);
      ins.setAttribute("data-ad-format", "auto");
      ins.setAttribute("data-full-width-responsive", "true");
      slotHost.appendChild(ins);

      const observer = new MutationObserver(() => {
        if (ins.getAttribute("data-ad-status") === "unfilled" && slotCard) {
          slotCard.style.display = "none";
        }
      });
      observer.observe(ins, { attributes: true, attributeFilter: ["data-ad-status"] });

      try {
        (window.adsbygoogle = window.adsbygoogle || []).push({});
      } catch (_) {
        if (slotCard) slotCard.style.display = "none";
      }
    }
  }

  window.addEventListener("storage", (e) => {
    if (e.key === ADS_PREFS_KEY || e.key === ADS_CONFIG_KEY) {
      slotPushedKey = "";
      renderWebsiteAds();
    }
  });

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", renderWebsiteAds);
  } else {
    renderWebsiteAds();
  }
})();
