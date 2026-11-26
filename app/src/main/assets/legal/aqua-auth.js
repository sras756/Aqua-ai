(function () {
  "use strict";

  const DEFAULT_CLIENT_ID = "299712147014-amb6enesbfid5ko65b0jir9affnkthrk.apps.googleusercontent.com";
  const USER_KEY = "aqua_google_user";
  const ACK_KEY = "aqua_legal_ack";
  const VAULT_PIN_KEY = "aqua_portal_vault_pin_v1";
  const VAULT_LOCKED_KEY = "aqua_portal_vault_locked_v1";
  const PASSKEY_KEY = "aqua_portal_passkeys_v1";
  const AUDIT_KEY = "aqua_portal_auth_audit_v1";

  const signedOutEl = document.getElementById("gsiSignedOutInfo");
  const signedInEl = document.getElementById("gsiSignedInInfo");
  const avatarEl = document.getElementById("gsiAvatar");
  const nameEl = document.getElementById("gsiName");
  const emailEl = document.getElementById("gsiEmail");
  const mountEl = document.getElementById("gsiButtonMount");
  const ackBtn = document.getElementById("ackLegalBtn");
  const ackBadge = document.getElementById("ackStatusBadge");
  const signOutBtn = document.getElementById("gsiSignOutBtn");
  const portalBar = document.getElementById("googlePortalAuth");

  let currentAquaId = "";
  let gsiInitScheduled = false;

  function resolveClientId() {
    try {
      const candidate = new URLSearchParams(window.location.search).get("clientId");
      if (candidate && /^[0-9]+-[a-zA-Z0-9_]+\.apps\.googleusercontent\.com$/.test(candidate)) {
        return candidate;
      }
    } catch (_) {}
    return DEFAULT_CLIENT_ID;
  }

  function safeParseJson(raw, fallback) {
    try {
      const parsed = JSON.parse(raw || "null");
      return parsed == null ? fallback : parsed;
    } catch (_) {
      return fallback;
    }
  }

  function getStoredUser() {
    const user = safeParseJson(localStorage.getItem(USER_KEY), null);
    return user && typeof user.email === "string" && user.email ? user : null;
  }

  function getStoredAck() {
    return safeParseJson(localStorage.getItem(ACK_KEY), null);
  }

  function isPortalVaultLocked(user) {
    if (!user) return false;
    const pinCfg = safeParseJson(localStorage.getItem(VAULT_PIN_KEY), null);
    if (!pinCfg || pinCfg.email !== user.email || !pinCfg.hash) return false;
    return localStorage.getItem(VAULT_LOCKED_KEY) === "1";
  }

  function toHex(bytes) {
    return Array.from(bytes).map((b) => b.toString(16).padStart(2, "0")).join("");
  }

  function toBase64Url(buf) {
    const bytes = new Uint8Array(buf);
    let bin = "";
    for (let i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i]);
    return btoa(bin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
  }

  function fromBase64Url(str) {
    const b64 = String(str || "").replace(/-/g, "+").replace(/_/g, "/");
    const padded = b64 + "=".repeat((4 - (b64.length % 4)) % 4);
    const bin = atob(padded);
    const bytes = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
    return bytes;
  }

  function constantTimeEqual(a, b) {
    if (!a || !b || a.length !== b.length) return false;
    let diff = 0;
    for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
    return diff === 0;
  }

  async function deriveAquaId(subOrEmail) {
    if (!subOrEmail) return "AQUA-UNVERIFIED";
    if (window.crypto && window.crypto.subtle && window.TextEncoder) {
      const digest = await window.crypto.subtle.digest("SHA-256", new TextEncoder().encode(String(subOrEmail).trim()));
      const hex = toHex(new Uint8Array(digest)).toUpperCase();
      return "AQUA-" + hex.slice(0, 4) + "-" + hex.slice(4, 8);
    }
    return "AQUA-VERIFIED";
  }

  async function pbkdf2PinHash(pin, saltBytes) {
    const enc = new TextEncoder().encode(pin);
    const keyMaterial = await window.crypto.subtle.importKey("raw", enc, "PBKDF2", false, ["deriveBits"]);
    const bits = await window.crypto.subtle.deriveBits(
      { name: "PBKDF2", salt: saltBytes, iterations: 100000, hash: "SHA-256" },
      keyMaterial,
      256
    );
    return toBase64Url(bits);
  }

  function decodeGoogleJwt(token) {
    const parts = (token || "").split(".");
    if (parts.length < 2) throw new Error("Invalid ID token");
    const bytes = fromBase64Url(parts[1]);
    return JSON.parse(new TextDecoder().decode(bytes));
  }

  function recordAudit(action, detail) {
    const list = safeParseJson(localStorage.getItem(AUDIT_KEY), []);
    const next = Array.isArray(list) ? list : [];
    next.unshift({
      ts: Date.now(),
      action: String(action || ""),
      detail: String(detail || "")
    });
    localStorage.setItem(AUDIT_KEY, JSON.stringify(next.slice(0, 12)));
  }

  function getAuditEntries() {
    const list = safeParseJson(localStorage.getItem(AUDIT_KEY), []);
    return Array.isArray(list) ? list : [];
  }

  function getUserPasskey(user) {
    if (!user) return null;
    const map = safeParseJson(localStorage.getItem(PASSKEY_KEY), {});
    return map && map[user.email] ? map[user.email] : null;
  }

  function injectStylesAndUi() {
    if (!document.getElementById("aquaAuthSystemStyles")) {
      const style = document.createElement("style");
      style.id = "aquaAuthSystemStyles";
      style.textContent = [
        ".aqua-auth-meta{display:flex;flex-wrap:wrap;align-items:center;gap:6px;margin-top:4px;}",
        ".aqua-id-pill{font-family:'JetBrains Mono',monospace;font-size:0.72rem;font-weight:700;padding:3px 9px;border-radius:999px;background:rgba(34,211,238,0.14);border:1px solid rgba(34,211,238,0.42);color:var(--cyan);}",
        ".aqua-source-pill{font-family:'JetBrains Mono',monospace;font-size:0.7rem;padding:3px 9px;border-radius:999px;background:rgba(45,212,191,0.12);border:1px solid rgba(45,212,191,0.36);color:var(--teal);}",
        ".aqua-lock-pill{font-family:'JetBrains Mono',monospace;font-size:0.7rem;font-weight:700;padding:3px 9px;border-radius:999px;background:rgba(251,191,36,0.14);border:1px solid rgba(251,191,36,0.42);color:#fbbf24;}",
        ".aqua-modal-backdrop{position:fixed;inset:0;z-index:120;background:rgba(2,8,18,0.78);backdrop-filter:blur(8px);display:none;align-items:center;justify-content:center;padding:18px;}",
        ".aqua-modal-backdrop.open{display:flex;}",
        ".aqua-modal-card{width:100%;max-width:540px;max-height:90vh;overflow-y:auto;background:var(--surface-solid,#0b192c);color:var(--text,#eaf6ff);border:1px solid var(--border-strong,rgba(34,211,238,0.45));border-radius:22px;padding:22px;box-shadow:0 24px 64px rgba(0,0,0,0.55);}",
        ".aqua-modal-head{display:flex;align-items:center;justify-content:space-between;gap:12px;margin-bottom:14px;}",
        ".aqua-modal-section{background:var(--surface-elevated,rgba(16,36,62,0.92));border:1px solid var(--border,rgba(56,189,248,0.22));border-radius:14px;padding:14px;margin-bottom:12px;}",
        ".aqua-modal-section h4{margin:0 0 8px;font-family:'Outfit',sans-serif;font-size:0.98rem;color:var(--cyan);}",
        ".aqua-kv{display:flex;justify-content:space-between;gap:10px;font-size:0.84rem;padding:4px 0;border-bottom:1px solid var(--border,rgba(56,189,248,0.16));}",
        ".aqua-kv:last-child{border-bottom:none;}",
        ".aqua-input-row{display:flex;flex-wrap:wrap;gap:8px;margin-top:8px;}",
        ".aqua-pin-input{flex:1;min-width:130px;padding:8px 12px;border-radius:10px;border:1px solid var(--border);background:var(--code-bg,rgba(3,11,22,0.72));color:var(--text);font-family:'JetBrains Mono',monospace;font-size:0.9rem;}",
        ".aqua-audit-row{display:flex;justify-content:space-between;gap:8px;font-size:0.78rem;padding:6px 0;border-bottom:1px solid var(--border,rgba(56,189,248,0.14));}",
        ".aqua-audit-row:last-child{border-bottom:none;}"
      ].join("");
      document.head.appendChild(style);
    }

    if (signedInEl && !document.getElementById("aquaAuthMetaRow")) {
      const metaRow = document.createElement("div");
      metaRow.id = "aquaAuthMetaRow";
      metaRow.className = "aqua-auth-meta";

      const idPill = document.createElement("span");
      idPill.id = "aquaIdPill";
      idPill.className = "aqua-id-pill";

      const srcPill = document.createElement("span");
      srcPill.id = "aquaSourcePill";
      srcPill.className = "aqua-source-pill";

      const lockPill = document.createElement("span");
      lockPill.id = "aquaLockStatusPill";
      lockPill.className = "aqua-lock-pill";
      lockPill.style.display = "none";

      metaRow.appendChild(idPill);
      metaRow.appendChild(srcPill);
      metaRow.appendChild(lockPill);
      const infoWrap = emailEl ? emailEl.parentElement : signedInEl;
      infoWrap.appendChild(metaRow);
    }

    const actionsEl = portalBar ? portalBar.querySelector(".gsi-actions") : null;
    if (actionsEl && !document.getElementById("aquaOpenVaultBtn")) {
      const vaultBtn = document.createElement("button");
      vaultBtn.type = "button";
      vaultBtn.id = "aquaOpenVaultBtn";
      vaultBtn.className = "icon-btn";
      vaultBtn.style.display = "none";
      vaultBtn.style.borderColor = "var(--cyan)";
      vaultBtn.style.color = "var(--cyan)";
      vaultBtn.textContent = "Aqua Auth Vault";
      vaultBtn.addEventListener("click", openVaultModal);
      actionsEl.insertBefore(vaultBtn, signOutBtn || null);
    }

    if (!document.getElementById("aquaAuthVaultModal")) {
      const modal = document.createElement("div");
      modal.id = "aquaAuthVaultModal";
      modal.className = "aqua-modal-backdrop";
      modal.setAttribute("role", "dialog");
      modal.setAttribute("aria-modal", "true");
      modal.setAttribute("aria-label", "Aqua AI Authentication Security Vault");
      modal.innerHTML = [
        '<div class="aqua-modal-card">',
        '  <div class="aqua-modal-head">',
        '    <div>',
        '      <div style="font-family:\'JetBrains Mono\',monospace;font-size:0.72rem;color:var(--teal);">AQUA AI IDENTITY SYSTEM</div>',
        '      <h3 style="margin:2px 0 0;font-family:\'Outfit\',sans-serif;font-size:1.25rem;">Authentication &amp; Security Vault</h3>',
        '    </div>',
        '    <button type="button" class="icon-btn" id="aquaCloseVaultBtn">Close</button>',
        '  </div>',
        '  <div id="aquaVaultLockedView" class="aqua-modal-section" style="display:none;">',
        '    <h4>Portal Vault Locked</h4>',
        '    <p style="margin:0 0 10px;font-size:0.86rem;color:var(--muted);">Verify your 6-digit Aqua Web PIN or registered Device Passkey to access identity controls.</p>',
        '    <div class="aqua-input-row">',
        '      <input type="password" inputmode="numeric" maxlength="6" id="aquaUnlockPinInput" class="aqua-pin-input" placeholder="6-digit Web PIN" />',
        '      <button type="button" class="icon-btn" id="aquaUnlockPinBtn" style="border-color:var(--cyan);color:var(--cyan);">Unlock</button>',
        '      <button type="button" class="icon-btn" id="aquaUnlockPasskeyBtn" style="display:none;border-color:var(--teal);color:var(--teal);">Verify Passkey</button>',
        '    </div>',
        '    <div id="aquaUnlockMsg" style="margin-top:8px;font-size:0.8rem;color:#fbbf24;"></div>',
        '  </div>',
        '  <div id="aquaVaultUnlockedView">',
        '    <div class="aqua-modal-section">',
        '      <h4>Verified Aqua Passport</h4>',
        '      <div class="aqua-kv"><span style="color:var(--muted);">Aqua ID</span><strong id="vaultAquaId"></strong></div>',
        '      <div class="aqua-kv"><span style="color:var(--muted);">Account Email</span><strong id="vaultEmail"></strong></div>',
        '      <div class="aqua-kv"><span style="color:var(--muted);">Provider Channel</span><strong id="vaultChannel"></strong></div>',
        '      <div class="aqua-kv"><span style="color:var(--muted);">Policy Ack</span><strong id="vaultAck"></strong></div>',
        '    </div>',
        '    <div class="aqua-modal-section">',
        '      <h4>Web Vault PIN (PBKDF2-HMAC-SHA256)</h4>',
        '      <p id="vaultPinStatus" style="margin:0 0 8px;font-size:0.84rem;color:var(--muted);"></p>',
        '      <div class="aqua-input-row">',
        '        <input type="password" inputmode="numeric" maxlength="6" id="vaultNewPinInput" class="aqua-pin-input" placeholder="New 6-digit PIN" />',
        '        <input type="password" inputmode="numeric" maxlength="6" id="vaultConfirmPinInput" class="aqua-pin-input" placeholder="Confirm PIN" />',
        '        <button type="button" class="icon-btn" id="vaultSavePinBtn" style="border-color:var(--cyan);color:var(--cyan);">Save Web PIN</button>',
        '      </div>',
        '      <div class="aqua-input-row" style="margin-top:10px;">',
        '        <button type="button" class="icon-btn" id="vaultLockNowBtn" style="display:none;border-color:#fbbf24;color:#fbbf24;">Lock Portal Session</button>',
        '        <button type="button" class="icon-btn" id="vaultDisablePinBtn" style="display:none;">Remove Web PIN</button>',
        '      </div>',
        '      <div id="vaultPinMsg" style="margin-top:8px;font-size:0.8rem;color:var(--teal);"></div>',
        '    </div>',
        '    <div class="aqua-modal-section">',
        '      <h4>Device Passkey (WebAuthn FIDO2)</h4>',
        '      <p id="vaultPasskeyStatus" style="margin:0 0 10px;font-size:0.84rem;color:var(--muted);"></p>',
        '      <div class="aqua-input-row">',
        '        <button type="button" class="icon-btn" id="vaultRegisterPasskeyBtn" style="border-color:var(--teal);color:var(--teal);">Register Device Passkey</button>',
        '        <button type="button" class="icon-btn" id="vaultVerifyPasskeyBtn" style="display:none;">Test Passkey</button>',
        '      </div>',
        '      <div id="vaultPasskeyMsg" style="margin-top:8px;font-size:0.8rem;color:var(--cyan);"></div>',
        '    </div>',
        '    <div class="aqua-modal-section">',
        '      <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:6px;">',
        '        <h4 style="margin:0;">Session Auth Events</h4>',
        '        <button type="button" class="icon-btn" id="vaultClearAuditBtn">Clear Log</button>',
        '      </div>',
        '      <div id="vaultAuditList"></div>',
        '    </div>',
        '  </div>',
        '</div>'
      ].join("");
      document.body.appendChild(modal);
      modal.addEventListener("click", (e) => {
        if (e.target === modal) modal.classList.remove("open");
      });
      document.getElementById("aquaCloseVaultBtn").addEventListener("click", () => {
        modal.classList.remove("open");
      });
      bindVaultModalHandlers();
    }
  }

  function bindVaultModalHandlers() {
    const savePinBtn = document.getElementById("vaultSavePinBtn");
    const lockNowBtn = document.getElementById("vaultLockNowBtn");
    const disablePinBtn = document.getElementById("vaultDisablePinBtn");
    const unlockPinBtn = document.getElementById("aquaUnlockPinBtn");
    const unlockPasskeyBtn = document.getElementById("aquaUnlockPasskeyBtn");
    const regPasskeyBtn = document.getElementById("vaultRegisterPasskeyBtn");
    const verifyPasskeyBtn = document.getElementById("vaultVerifyPasskeyBtn");
    const clearAuditBtn = document.getElementById("vaultClearAuditBtn");

    if (savePinBtn) {
      savePinBtn.addEventListener("click", async () => {
        const user = getStoredUser();
        const msgEl = document.getElementById("vaultPinMsg");
        const p1 = (document.getElementById("vaultNewPinInput").value || "").trim();
        const p2 = (document.getElementById("vaultConfirmPinInput").value || "").trim();
        if (!user) return;
        if (!/^\d{6}$/.test(p1)) {
          msgEl.textContent = "Enter exactly 6 digits.";
          return;
        }
        if (p1 !== p2) {
          msgEl.textContent = "PIN values do not match.";
          return;
        }
        if (!window.crypto || !window.crypto.subtle) {
          msgEl.textContent = "Web Crypto PBKDF2 requires an HTTPS or modern WebView context.";
          return;
        }
        const salt = new Uint8Array(16);
        window.crypto.getRandomValues(salt);
        const hash = await pbkdf2PinHash(p1, salt);
        localStorage.setItem(VAULT_PIN_KEY, JSON.stringify({
          email: user.email,
          salt: toBase64Url(salt),
          hash: hash,
          iterations: 100000
        }));
        localStorage.removeItem(VAULT_LOCKED_KEY);
        document.getElementById("vaultNewPinInput").value = "";
        document.getElementById("vaultConfirmPinInput").value = "";
        msgEl.textContent = "Web Vault PIN saved (PBKDF2-HMAC-SHA256).";
        recordAudit("Web Vault PIN Configured", "PBKDF2-HMAC-SHA256 salted verifier stored");
        renderAuthState();
        refreshVaultModalContent();
      });
    }

    if (lockNowBtn) {
      lockNowBtn.addEventListener("click", () => {
        localStorage.setItem(VAULT_LOCKED_KEY, "1");
        recordAudit("Portal Vault Locked", "Manual lock activated");
        renderAuthState();
        refreshVaultModalContent();
      });
    }

    if (disablePinBtn) {
      disablePinBtn.addEventListener("click", () => {
        localStorage.removeItem(VAULT_PIN_KEY);
        localStorage.removeItem(VAULT_LOCKED_KEY);
        document.getElementById("vaultPinMsg").textContent = "Web Vault PIN removed.";
        recordAudit("Web Vault PIN Removed", "Portal PIN lock cleared");
        renderAuthState();
        refreshVaultModalContent();
      });
    }

    if (unlockPinBtn) {
      unlockPinBtn.addEventListener("click", async () => {
        const user = getStoredUser();
        const msgEl = document.getElementById("aquaUnlockMsg");
        const candidate = (document.getElementById("aquaUnlockPinInput").value || "").trim();
        const cfg = safeParseJson(localStorage.getItem(VAULT_PIN_KEY), null);
        if (!user || !cfg || cfg.email !== user.email) {
          localStorage.removeItem(VAULT_LOCKED_KEY);
          refreshVaultModalContent();
          return;
        }
        if (!/^\d{6}$/.test(candidate)) {
          msgEl.textContent = "Enter your 6-digit Web PIN.";
          return;
        }
        const computed = await pbkdf2PinHash(candidate, fromBase64Url(cfg.salt));
        if (constantTimeEqual(computed, cfg.hash)) {
          localStorage.removeItem(VAULT_LOCKED_KEY);
          document.getElementById("aquaUnlockPinInput").value = "";
          msgEl.textContent = "";
          recordAudit("Portal Vault Unlocked", "Verified with Web PIN");
          renderAuthState();
          refreshVaultModalContent();
        } else {
          msgEl.textContent = "Incorrect Web PIN.";
        }
      });
    }

    if (regPasskeyBtn) {
      regPasskeyBtn.addEventListener("click", async () => {
        const user = getStoredUser();
        const msgEl = document.getElementById("vaultPasskeyMsg");
        if (!user) return;
        if (!window.PublicKeyCredential || !navigator.credentials || !window.isSecureContext) {
          msgEl.textContent = "WebAuthn Passkeys require HTTPS (open https://sras756.github.io/Aqua-ai/).";
          return;
        }
        try {
          const challenge = new Uint8Array(32);
          window.crypto.getRandomValues(challenge);
          const userIdBytes = new TextEncoder().encode(user.sub || user.email);
          const cred = await navigator.credentials.create({
            publicKey: {
              challenge,
              rp: { name: "Aqua AI Portal", id: window.location.hostname },
              user: {
                id: userIdBytes.slice(0, 64),
                name: user.email,
                displayName: user.name || user.email
              },
              pubKeyCredParams: [
                { type: "public-key", alg: -7 },
                { type: "public-key", alg: -257 }
              ],
              authenticatorSelection: { userVerification: "preferred" },
              timeout: 60000
            }
          });
          if (cred && cred.rawId) {
            const map = safeParseJson(localStorage.getItem(PASSKEY_KEY), {});
            map[user.email] = {
              id: toBase64Url(cred.rawId),
              createdAt: new Date().toISOString()
            };
            localStorage.setItem(PASSKEY_KEY, JSON.stringify(map));
            msgEl.textContent = "Device Passkey registered successfully.";
            recordAudit("Device Passkey Registered", "WebAuthn credential bound to " + (currentAquaId || "Aqua ID"));
            refreshVaultModalContent();
          }
        } catch (err) {
          msgEl.textContent = "Passkey registration cancelled or unavailable (" + (err && err.name ? err.name : "Error") + ").";
        }
      });
    }

    async function verifyPasskeyFlow(targetMsgId) {
      const user = getStoredUser();
      const msgEl = document.getElementById(targetMsgId);
      const saved = getUserPasskey(user);
      if (!user || !saved || !window.PublicKeyCredential || !navigator.credentials) return;
      try {
        const challenge = new Uint8Array(32);
        window.crypto.getRandomValues(challenge);
        const assertion = await navigator.credentials.get({
          publicKey: {
            challenge,
            allowCredentials: [{ type: "public-key", id: fromBase64Url(saved.id) }],
            userVerification: "preferred",
            timeout: 60000
          }
        });
        if (assertion) {
          localStorage.removeItem(VAULT_LOCKED_KEY);
          if (msgEl) msgEl.textContent = "Passkey verified successfully.";
          recordAudit("Passkey Verified", "WebAuthn assertion succeeded");
          renderAuthState();
          refreshVaultModalContent();
        }
      } catch (err) {
        if (msgEl) msgEl.textContent = "Passkey check cancelled (" + (err && err.name ? err.name : "Error") + ").";
      }
    }

    if (verifyPasskeyBtn) {
      verifyPasskeyBtn.addEventListener("click", () => verifyPasskeyFlow("vaultPasskeyMsg"));
    }
    if (unlockPasskeyBtn) {
      unlockPasskeyBtn.addEventListener("click", () => verifyPasskeyFlow("aquaUnlockMsg"));
    }
    if (clearAuditBtn) {
      clearAuditBtn.addEventListener("click", () => {
        localStorage.removeItem(AUDIT_KEY);
        refreshVaultModalContent();
      });
    }
  }

  function openVaultModal() {
    const modal = document.getElementById("aquaAuthVaultModal");
    if (!modal) return;
    refreshVaultModalContent();
    modal.classList.add("open");
  }

  function refreshVaultModalContent() {
    const user = getStoredUser();
    if (!user) return;
    const locked = isPortalVaultLocked(user);
    const lockedView = document.getElementById("aquaVaultLockedView");
    const unlockedView = document.getElementById("aquaVaultUnlockedView");
    const passkey = getUserPasskey(user);

    if (lockedView) lockedView.style.display = locked ? "block" : "none";
    if (unlockedView) unlockedView.style.display = locked ? "none" : "block";

    const unlockPasskeyBtn = document.getElementById("aquaUnlockPasskeyBtn");
    if (unlockPasskeyBtn) {
      unlockPasskeyBtn.style.display = passkey && window.isSecureContext && window.PublicKeyCredential ? "inline-flex" : "none";
    }
    if (locked) return;

    const ack = getStoredAck();
    const isNative = Boolean(window.AquaAndroidPortal && typeof window.AquaAndroidPortal.requestNativeGoogleSignIn === "function");
    document.getElementById("vaultAquaId").textContent = currentAquaId || user.aquaId || "AQUA-VERIFIED";
    document.getElementById("vaultEmail").textContent = user.email;
    document.getElementById("vaultChannel").textContent = isNative ? "Aqua Android App (Firebase + Google)" : "Web Portal (Google Identity Services)";
    document.getElementById("vaultAck").textContent = (ack && ack.email === user.email && ack.timestamp)
      ? ("Verified " + ack.timestamp)
      : "Pending Acknowledge";

    const pinCfg = safeParseJson(localStorage.getItem(VAULT_PIN_KEY), null);
    const hasPin = Boolean(pinCfg && pinCfg.email === user.email && pinCfg.hash);
    document.getElementById("vaultPinStatus").textContent = hasPin
      ? "Web Vault PIN is active (100k PBKDF2-HMAC-SHA256 iterations)."
      : "No Web Vault PIN set. Add an optional 6-digit PIN to lock your portal session.";
    document.getElementById("vaultLockNowBtn").style.display = hasPin ? "inline-flex" : "none";
    document.getElementById("vaultDisablePinBtn").style.display = hasPin ? "inline-flex" : "none";

    const passkeySupported = Boolean(window.PublicKeyCredential && navigator.credentials && window.isSecureContext);
    const pkStatusEl = document.getElementById("vaultPasskeyStatus");
    const pkVerifyBtn = document.getElementById("vaultVerifyPasskeyBtn");
    if (!passkeySupported) {
      pkStatusEl.textContent = "WebAuthn Passkeys require an HTTPS secure context (available on https://sras756.github.io/Aqua-ai/).";
      if (pkVerifyBtn) pkVerifyBtn.style.display = "none";
    } else if (passkey) {
      pkStatusEl.textContent = "Device Passkey bound (" + String(passkey.createdAt || "").slice(0, 10) + ").";
      if (pkVerifyBtn) pkVerifyBtn.style.display = "inline-flex";
    } else {
      pkStatusEl.textContent = "Bind biometrics / hardware key to this portal via FIDO2 WebAuthn.";
      if (pkVerifyBtn) pkVerifyBtn.style.display = "none";
    }

    const auditListEl = document.getElementById("vaultAuditList");
    if (auditListEl) {
      auditListEl.innerHTML = "";
      const entries = getAuditEntries();
      if (entries.length === 0) {
        const empty = document.createElement("div");
        empty.style.cssText = "font-size:0.8rem;color:var(--muted);";
        empty.textContent = "No portal auth events recorded in this browser yet.";
        auditListEl.appendChild(empty);
      } else {
        entries.slice(0, 6).forEach((entry) => {
          const row = document.createElement("div");
          row.className = "aqua-audit-row";
          const left = document.createElement("div");
          const title = document.createElement("strong");
          title.textContent = entry.action;
          const detail = document.createElement("div");
          detail.style.color = "var(--muted)";
          detail.textContent = entry.detail;
          left.appendChild(title);
          left.appendChild(detail);

          const right = document.createElement("span");
          right.style.cssText = "color:var(--cyan);font-family:'JetBrains Mono',monospace;white-space:nowrap;";
          right.textContent = new Date(entry.ts).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" });

          row.appendChild(left);
          row.appendChild(right);
          auditListEl.appendChild(row);
        });
      }
    }
  }

  function renderAuthState() {
    injectStylesAndUi();
    const user = getStoredUser();
    const ack = getStoredAck();
    const vaultBtn = document.getElementById("aquaOpenVaultBtn");
    const idPill = document.getElementById("aquaIdPill");
    const srcPill = document.getElementById("aquaSourcePill");
    const lockPill = document.getElementById("aquaLockStatusPill");

    if (user) {
      if (signedOutEl) signedOutEl.style.display = "none";
      if (signedInEl) signedInEl.style.display = "flex";
      if (nameEl) nameEl.textContent = user.name || "Aqua AI Account";
      if (emailEl) emailEl.textContent = user.email;
      if (avatarEl) {
        if (user.picture && /^https:\/\//i.test(user.picture)) {
          avatarEl.src = user.picture;
          avatarEl.style.display = "block";
        } else {
          avatarEl.style.display = "none";
        }
      }
      if (mountEl) mountEl.style.display = "none";
      if (signOutBtn) signOutBtn.style.display = "inline-flex";
      if (vaultBtn) vaultBtn.style.display = "inline-flex";

      const isNative = Boolean(window.AquaAndroidPortal && typeof window.AquaAndroidPortal.requestNativeGoogleSignIn === "function");
      if (srcPill) srcPill.textContent = isNative ? "App Verified" : "Google Web Auth";

      const locked = isPortalVaultLocked(user);
      if (lockPill) {
        lockPill.style.display = locked ? "inline-block" : "none";
        lockPill.textContent = "Vault Locked";
      }

      if (user.aquaId) {
        currentAquaId = user.aquaId;
        if (idPill) idPill.textContent = user.aquaId;
      } else {
        deriveAquaId(user.sub || user.email).then((derived) => {
          currentAquaId = derived;
          if (idPill) idPill.textContent = derived;
        });
      }

      if (ackBtn && ackBadge) {
        if (ack && ack.email === user.email && ack.timestamp) {
          ackBtn.style.display = "none";
          ackBadge.style.display = "inline-block";
          ackBadge.textContent = "✓ Policy Verified • " + ack.timestamp;
        } else {
          ackBtn.style.display = "inline-flex";
          ackBadge.style.display = "none";
        }
      }
    } else {
      if (signedOutEl) signedOutEl.style.display = "flex";
      if (signedInEl) signedInEl.style.display = "none";
      if (mountEl) mountEl.style.display = "block";
      if (ackBtn) ackBtn.style.display = "none";
      if (ackBadge) ackBadge.style.display = "none";
      if (signOutBtn) signOutBtn.style.display = "none";
      if (vaultBtn) vaultBtn.style.display = "none";
    }
  }

  function renderNativeAndroidSignInButton() {
    if (!mountEl || mountEl.querySelector("#aquaNativeSignInBtn")) return;
    mountEl.innerHTML = "";
    const btn = document.createElement("button");
    btn.type = "button";
    btn.id = "aquaNativeSignInBtn";
    btn.className = "icon-btn";
    btn.style.borderColor = "var(--cyan)";
    btn.style.color = "var(--cyan)";
    btn.textContent = "G  Sign in with Aqua App";
    btn.addEventListener("click", () => {
      if (window.AquaAndroidPortal && window.AquaAndroidPortal.requestNativeGoogleSignIn) {
        window.AquaAndroidPortal.requestNativeGoogleSignIn();
      }
    });
    mountEl.appendChild(btn);
  }

  function notifyPortalChanged() {
    renderAuthState();
    if (typeof window.__aquaOnComplianceReeval === "function") {
      window.__aquaOnComplianceReeval();
    }
  }

  window.__aquaOnPortalAuthChanged = notifyPortalChanged;
  window.__aquaPortalNativeSignInSuccess = function (jsonText) {
    const parsed = typeof jsonText === "string" ? safeParseJson(jsonText, null) : jsonText;
    if (parsed && parsed.email) {
      localStorage.setItem(USER_KEY, JSON.stringify(parsed));
      recordAudit("Signed In via Aqua App", parsed.email);
      notifyPortalChanged();
    }
  };

  if (ackBtn) {
    ackBtn.addEventListener("click", () => {
      const user = getStoredUser();
      if (!user) return;
      const now = new Date().toLocaleDateString(undefined, { year: "numeric", month: "short", day: "numeric" });
      localStorage.setItem(ACK_KEY, JSON.stringify({ email: user.email, timestamp: now }));
      recordAudit("Legal Policy Verified", "Confirmed Privacy & Terms for " + user.email);
      notifyPortalChanged();
    });
  }

  if (signOutBtn) {
    signOutBtn.addEventListener("click", () => {
      const prev = getStoredUser();
      localStorage.removeItem(USER_KEY);
      localStorage.removeItem(VAULT_LOCKED_KEY);
      const modal = document.getElementById("aquaAuthVaultModal");
      if (modal) modal.classList.remove("open");
      if (prev) recordAudit("Signed Out", prev.email);
      if (window.google && google.accounts && google.accounts.id) {
        google.accounts.id.disableAutoSelect();
      }
      if (window.AquaAndroidPortal && typeof window.AquaAndroidPortal.requestNativeSignOut === "function") {
        window.AquaAndroidPortal.requestNativeSignOut();
      }
      notifyPortalChanged();
      initGsi();
    });
  }

  window.addEventListener("storage", (e) => {
    if ([USER_KEY, ACK_KEY, VAULT_PIN_KEY, VAULT_LOCKED_KEY, PASSKEY_KEY].includes(e.key)) {
      notifyPortalChanged();
    }
  });

  function initGsi() {
    if (window.AquaAndroidPortal && typeof window.AquaAndroidPortal.requestNativeGoogleSignIn === "function") {
      const nativeUser = safeParseJson(window.AquaAndroidPortal.getSignedInUserJson(), null);
      if (nativeUser && nativeUser.email) {
        localStorage.setItem(USER_KEY, JSON.stringify(nativeUser));
      }
      renderNativeAndroidSignInButton();
      notifyPortalChanged();
      return;
    }

    if (window.location.protocol === "file:") {
      if (mountEl && !mountEl.hasChildNodes()) {
        const note = document.createElement("span");
        note.style.cssText = "font-size:0.78rem;color:var(--muted);";
        note.textContent = "Open HTTPS portal or Aqua App for live Google Sign-In";
        mountEl.appendChild(note);
      }
      renderAuthState();
      return;
    }

    if (window.google && google.accounts && google.accounts.id && mountEl) {
      if (!gsiInitScheduled) {
        gsiInitScheduled = true;
        google.accounts.id.initialize({
          client_id: resolveClientId(),
          ux_mode: "popup",
          callback: (response) => {
            try {
              const payload = decodeGoogleJwt(response.credential);
              localStorage.setItem(USER_KEY, JSON.stringify({
                sub: payload.sub || "",
                name: payload.name || "Aqua AI User",
                email: payload.email || "",
                picture: payload.picture || ""
              }));
              recordAudit("Signed In via Google Web Auth", payload.email || "");
              notifyPortalChanged();
            } catch (err) {
              console.error("Failed to verify Google credential", err);
            }
          }
        });
      }
      mountEl.innerHTML = "";
      google.accounts.id.renderButton(mountEl, {
        theme: document.documentElement.getAttribute("data-theme") === "light" ? "outline" : "filled_black",
        size: "large",
        shape: "pill",
        text: "signin_with"
      });
    } else {
      setTimeout(initGsi, 250);
    }
  }

  renderAuthState();
  window.addEventListener("load", initGsi);
})();
