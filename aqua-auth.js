(function () {
  "use strict";

  const DEFAULT_CLIENT_ID = "299712147014-amb6enesbfid5ko65b0jir9affnkthrk.apps.googleusercontent.com";
  const USER_KEY = "aqua_google_user";
  const ACK_KEY = "aqua_legal_ack";
  const VAULT_PIN_KEY = "aqua_portal_vault_pin_v1";
  const VAULT_LOCKED_KEY = "aqua_portal_vault_locked_v1";
  const PASSKEY_KEY = "aqua_portal_passkeys_v1";
  const AUDIT_KEY = "aqua_portal_auth_audit_v1";
  const OWN_ACCOUNTS_KEY = "aqua_own_accounts_v1";
  const MAX_FAILED_ATTEMPTS = 5;
  const COOLDOWN_MS = 30000;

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
  const inlineMountEl = document.getElementById("aquaInlineAuthMount");

  let currentAquaId = "";
  let gsiInitScheduled = false;
  let activeOwnTab = "signin";
  let pendingRecoveryReveal = null;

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

  function loadOwnAccountsMap() {
    const map = safeParseJson(localStorage.getItem(OWN_ACCOUNTS_KEY), {});
    return map && typeof map === "object" && !Array.isArray(map) ? map : {};
  }

  function saveOwnAccountsMap(map) {
    localStorage.setItem(OWN_ACCOUNTS_KEY, JSON.stringify(map || {}));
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

  async function deriveOwnUid(normalizedIdentifier) {
    if (window.crypto && window.crypto.subtle && window.TextEncoder) {
      const digest = await window.crypto.subtle.digest("SHA-256", new TextEncoder().encode("aqua_own:" + normalizedIdentifier));
      return "aqua_" + toHex(new Uint8Array(digest)).slice(0, 24);
    }
    return "aqua_" + normalizedIdentifier.replace(/[^a-z0-9]/g, "_").slice(0, 24);
  }

  async function pbkdf2Hash(secretText, saltBytes) {
    if (!window.crypto || !window.crypto.subtle) {
      throw new Error("Web Crypto PBKDF2 requires an HTTPS context.");
    }
    const enc = new TextEncoder().encode(secretText);
    const keyMaterial = await window.crypto.subtle.importKey("raw", enc, "PBKDF2", false, ["deriveBits"]);
    const bits = await window.crypto.subtle.deriveBits(
      { name: "PBKDF2", salt: saltBytes, iterations: 100000, hash: "SHA-256" },
      keyMaterial,
      256
    );
    return toBase64Url(bits);
  }

  function normalizeIdentifier(raw) {
    const cleaned = String(raw || "").trim().toLowerCase();
    const emailRe = /^[a-z0-9+_.-]+@[a-z0-9.-]+\.[a-z]{2,}$/i;
    const handleRe = /^@[a-z0-9_]{3,24}$/;
    return emailRe.test(cleaned) || handleRe.test(cleaned) ? cleaned : null;
  }

  function deriveEmailFromIdentifier(identifier) {
    return identifier.startsWith("@") ? (identifier.slice(1) + "@aqua.id") : identifier;
  }

  function validatePasswordStrength(password) {
    const pw = String(password || "");
    if (pw.length < 8) return "Password must be at least 8 characters.";
    if (pw.length > 128) return "Password must be 128 characters or fewer.";
    if (!/[a-zA-Z]/.test(pw) || !/[0-9!@#$%^&*()_+\-=\[\]{};':"\\|,.<>/?]/.test(pw)) {
      return "Password must include at least one letter and one number or symbol.";
    }
    return null;
  }

  function generateRecoveryKey() {
    const alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    const rnd = new Uint8Array(12);
    window.crypto.getRandomValues(rnd);
    let raw = "";
    for (let i = 0; i < rnd.length; i++) {
      raw += alphabet[rnd[i] % alphabet.length];
    }
    return "AQUA-" + raw.slice(0, 4) + "-" + raw.slice(4, 8) + "-" + raw.slice(8, 12);
  }

  function normalizeRecoveryKey(raw) {
    return String(raw || "").trim().toUpperCase().replace(/^AQUA-/, "").replace(/[^A-Z0-9]/g, "");
  }

  function findOwnAccount(accountsMap, rawIdentifier) {
    const query = String(rawIdentifier || "").trim().toLowerCase();
    if (!query) return null;
    const keys = Object.keys(accountsMap);
    for (let i = 0; i < keys.length; i++) {
      const acc = accountsMap[keys[i]];
      if (acc && (acc.identifier === query || acc.email === query || acc.uid === query)) {
        return acc;
      }
    }
    return null;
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

  function getPasskeyForOwnAccount(acc) {
    if (!acc || !acc.email) return null;
    const map = safeParseJson(localStorage.getItem(PASSKEY_KEY), {});
    return map && map[acc.email] ? map[acc.email] : null;
  }

  function buildOwnAuthMarkup(prefix) {
    return [
      '<div class="aqua-auth-card-head">',
      '  <div>',
      '    <div style="font-family:\'JetBrains Mono\',monospace;font-size:0.72rem;color:var(--teal);font-weight:700;">AQUA AI OWN AUTHENTICATION</div>',
      '    <strong style="display:block;font-family:\'Outfit\',sans-serif;font-size:1.12rem;margin-top:2px;">Aqua AI Account Sign-In, Registration &amp; Recovery</strong>',
      '  </div>',
      '  <span class="aqua-id-pill">PBKDF2 + Web Crypto</span>',
      '</div>',
      '<div id="' + prefix + 'TabRow" class="aqua-tab-row">',
      '  <button type="button" class="aqua-tab-btn active" data-own-tab="signin">Sign In</button>',
      '  <button type="button" class="aqua-tab-btn" data-own-tab="register">Create Account</button>',
      '  <button type="button" class="aqua-tab-btn" data-own-tab="recover">Recover</button>',
      '</div>',
      '<div id="' + prefix + 'Feedback" class="aqua-feedback-box" style="display:none;"></div>',
      '<div id="' + prefix + 'SignInPanel" class="aqua-modal-section">',
      '  <h4>Sign In with Aqua Account</h4>',
      '  <div id="' + prefix + 'SavedChips" style="display:flex;flex-wrap:wrap;gap:6px;margin-bottom:8px;"></div>',
      '  <div class="aqua-field-stack">',
      '    <input type="text" id="' + prefix + 'SignInId" class="aqua-pin-input" placeholder="Email or @handle (e.g. you@domain.com or @handle)" autocomplete="username" />',
      '    <div class="aqua-pw-wrap">',
      '      <input type="password" id="' + prefix + 'SignInPw" class="aqua-pin-input" placeholder="Aqua Password" autocomplete="current-password" />',
      '      <button type="button" class="icon-btn aqua-pw-toggle" data-pw-target="' + prefix + 'SignInPw">Show</button>',
      '    </div>',
      '    <button type="button" class="icon-btn aqua-primary-cta" id="' + prefix + 'SignInSubmit">Sign In to Aqua AI</button>',
      '    <button type="button" class="icon-btn" id="' + prefix + 'PasskeySignInBtn" style="display:none;justify-content:center;border-color:var(--teal);color:var(--teal);">Sign In with Device Passkey</button>',
      '  </div>',
      '  <div class="aqua-helper-links">',
      '    <button type="button" class="aqua-link-btn" data-jump-tab="recover">Forgot password?</button>',
      '    <button type="button" class="aqua-link-btn" data-jump-tab="register">New user? Register</button>',
      '  </div>',
      '</div>',
      '<div id="' + prefix + 'RegisterPanel" class="aqua-modal-section" style="display:none;">',
      '  <h4>Create First-Party Aqua AI Account</h4>',
      '  <p style="margin:0 0 8px;font-size:0.82rem;color:var(--muted);">Salted PBKDF2-HMAC-SHA256 (100,000 iterations) in your browser with a one-time Recovery Key. Zero pre-seeded accounts.</p>',
      '  <div class="aqua-field-stack">',
      '    <input type="text" id="' + prefix + 'RegName" class="aqua-pin-input" placeholder="Display Name (2-40 chars)" autocomplete="name" />',
      '    <input type="text" id="' + prefix + 'RegId" class="aqua-pin-input" placeholder="Email or @handle" autocomplete="username" />',
      '    <div class="aqua-pw-wrap">',
      '      <input type="password" id="' + prefix + 'RegPw" class="aqua-pin-input" placeholder="Password (8+ chars, letter + number/symbol)" autocomplete="new-password" />',
      '      <button type="button" class="icon-btn aqua-pw-toggle" data-pw-target="' + prefix + 'RegPw">Show</button>',
      '    </div>',
      '    <input type="password" id="' + prefix + 'RegConfirm" class="aqua-pin-input" placeholder="Confirm Password" autocomplete="new-password" />',
      '    <input type="password" inputmode="numeric" maxlength="6" id="' + prefix + 'RegOptionalPin" class="aqua-pin-input" placeholder="Optional 6-Digit Web Vault PIN (leave blank or 6 digits)" />',
      '    <button type="button" class="icon-btn aqua-primary-cta" id="' + prefix + 'RegSubmit">Create Aqua AI Account</button>',
      '  </div>',
      '</div>',
      '<div id="' + prefix + 'RecoverPanel" class="aqua-modal-section" style="display:none;">',
      '  <h4>Reset Password with Recovery Key</h4>',
      '  <p style="margin:0 0 8px;font-size:0.82rem;color:var(--muted);">Use the one-time Recovery Key issued when you created your account to set a new password and rotate your key.</p>',
      '  <div class="aqua-field-stack">',
      '    <input type="text" id="' + prefix + 'RecId" class="aqua-pin-input" placeholder="Email or @handle" />',
      '    <input type="text" id="' + prefix + 'RecKey" class="aqua-pin-input" placeholder="Recovery Key (AQUA-XXXX-XXXX-XXXX)" />',
      '    <div class="aqua-pw-wrap">',
      '      <input type="password" id="' + prefix + 'RecNewPw" class="aqua-pin-input" placeholder="New Password (8+ chars, letter + number/symbol)" autocomplete="new-password" />',
      '      <button type="button" class="icon-btn aqua-pw-toggle" data-pw-target="' + prefix + 'RecNewPw">Show</button>',
      '    </div>',
      '    <button type="button" class="icon-btn aqua-teal-cta" id="' + prefix + 'RecSubmit">Reset Password &amp; Rotate Key</button>',
      '  </div>',
      '</div>',
      '<div id="' + prefix + 'RecoveryRevealPanel" class="aqua-modal-section" style="display:none;">',
      '  <h4 id="' + prefix + 'RecoveryTitle">Save Your One-Time Recovery Key</h4>',
      '  <p style="margin:0;font-size:0.84rem;color:var(--muted);">Store this key safely. It is hashed locally and cannot be recovered if lost.</p>',
      '  <div id="' + prefix + 'RecoveryKeyBox" class="aqua-recovery-box"></div>',
      '  <div class="aqua-input-row">',
      '    <button type="button" class="icon-btn" id="' + prefix + 'CopyRecoveryBtn" style="flex:1;justify-content:center;">Copy Recovery Key</button>',
      '    <button type="button" class="icon-btn aqua-primary-cta" id="' + prefix + 'ContinueRecoveryBtn" style="flex:1;">Continue Signed In</button>',
      '  </div>',
      '</div>'
    ].join("");
  }

  function injectStylesAndUi() {
    if (!document.getElementById("aquaAuthSystemStyles")) {
      const style = document.createElement("style");
      style.id = "aquaAuthSystemStyles";
      style.textContent = [
        ".aqua-auth-meta{display:flex;flex-wrap:wrap;align-items:center;gap:6px;margin-top:4px;}",
        ".aqua-id-pill{font-family:'JetBrains Mono',monospace;font-size:0.72rem;font-weight:700;padding:3px 9px;border-radius:999px;background:rgba(34,211,238,0.14);border:1px solid rgba(34,211,238,0.42);color:var(--cyan);white-space:nowrap;}",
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
        ".aqua-field-stack{display:grid;gap:9px;margin-top:8px;}",
        ".aqua-pw-wrap{display:flex;align-items:center;gap:6px;}",
        ".aqua-pin-input{flex:1;min-width:130px;padding:10px 12px;border-radius:10px;border:1px solid var(--border);background:var(--code-bg,rgba(3,11,22,0.72));color:var(--text);font-family:'JetBrains Mono',monospace;font-size:0.86rem;box-sizing:border-box;width:100%;}",
        ".aqua-tab-row{display:flex;flex-wrap:wrap;gap:8px;margin-bottom:12px;}",
        ".aqua-tab-btn{cursor:pointer;padding:7px 14px;border-radius:999px;border:1px solid var(--border);background:var(--surface-elevated);color:var(--muted);font-weight:700;font-size:0.82rem;}",
        ".aqua-tab-btn.active{background:rgba(34,211,238,0.18);border-color:var(--cyan);color:var(--cyan);}",
        ".aqua-audit-row{display:flex;justify-content:space-between;gap:8px;font-size:0.78rem;padding:6px 0;border-bottom:1px solid var(--border,rgba(56,189,248,0.14));}",
        ".aqua-audit-row:last-child{border-bottom:none;}",
        ".aqua-recovery-box{font-family:'JetBrains Mono',monospace;font-size:1.05rem;font-weight:700;letter-spacing:0.06em;text-align:center;color:var(--cyan);background:rgba(3,11,22,0.85);border:1px solid var(--cyan);border-radius:12px;padding:12px;margin:10px 0;}",
        ".aqua-inline-shell{width:100%;margin-top:14px;padding-top:14px;border-top:1px solid var(--border);}",
        ".aqua-auth-card-head{display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:10px;margin-bottom:12px;}",
        ".aqua-feedback-box{margin-bottom:10px;padding:10px 12px;border-radius:10px;font-size:0.84rem;}",
        ".aqua-primary-cta{justify-content:center;border-color:var(--cyan)!important;color:#031320!important;background:var(--cyan)!important;font-weight:700!important;}",
        ".aqua-teal-cta{justify-content:center;border-color:var(--teal)!important;color:#031320!important;background:var(--teal)!important;font-weight:700!important;}",
        ".aqua-helper-links{display:flex;justify-content:space-between;align-items:center;flex-wrap:wrap;gap:8px;margin-top:10px;}",
        ".aqua-link-btn{background:none;border:none;padding:4px 2px;cursor:pointer;font-family:inherit;font-size:0.82rem;font-weight:600;color:var(--cyan);}",
        ".aqua-or-divider{display:flex;align-items:center;gap:12px;margin:12px 0 6px;font-family:'JetBrains Mono',monospace;font-size:0.72rem;color:var(--muted);letter-spacing:0.06em;}",
        ".aqua-or-divider::before,.aqua-or-divider::after{content:'';flex:1;height:1px;background:var(--border);}"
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
    if (actionsEl && !document.getElementById("aquaOwnAuthOpenBtn")) {
      const ownBtn = document.createElement("button");
      ownBtn.type = "button";
      ownBtn.id = "aquaOwnAuthOpenBtn";
      ownBtn.className = "icon-btn";
      ownBtn.style.borderColor = "var(--cyan)";
      ownBtn.style.color = "var(--cyan)";
      ownBtn.style.background = "rgba(34,211,238,0.12)";
      ownBtn.textContent = "Aqua Sign In / Register";
      ownBtn.addEventListener("click", () => openOwnAuthModal("signin"));
      actionsEl.insertBefore(ownBtn, mountEl || actionsEl.firstChild);
    }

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

    if (inlineMountEl && !document.getElementById("aquaInlineAuthShell")) {
      const shell = document.createElement("div");
      shell.id = "aquaInlineAuthShell";
      shell.className = "aqua-inline-shell";
      shell.innerHTML = buildOwnAuthMarkup("aquaInline");
      inlineMountEl.appendChild(shell);
      bindOwnAuthHandlers("aquaInline", false);
    }

    if (!document.getElementById("aquaOwnAuthModal")) {
      const ownModal = document.createElement("div");
      ownModal.id = "aquaOwnAuthModal";
      ownModal.className = "aqua-modal-backdrop";
      ownModal.setAttribute("role", "dialog");
      ownModal.setAttribute("aria-modal", "true");
      ownModal.setAttribute("aria-label", "Aqua AI Own Account Sign-In and Registration");
      ownModal.innerHTML = [
        '<div class="aqua-modal-card">',
        '  <div class="aqua-modal-head">',
        '    <div>',
        '      <div style="font-family:\'JetBrains Mono\',monospace;font-size:0.72rem;color:var(--teal);">AQUA AI IDENTITY PORTAL</div>',
        '      <h3 style="margin:2px 0 0;font-family:\'Outfit\',sans-serif;font-size:1.22rem;">Aqua Account Authentication</h3>',
        '    </div>',
        '    <button type="button" class="icon-btn" id="aquaCloseOwnAuthBtn">Close</button>',
        '  </div>',
        buildOwnAuthMarkup("aquaWeb"),
        '</div>'
      ].join("");
      document.body.appendChild(ownModal);
      ownModal.addEventListener("click", (e) => {
        if (e.target === ownModal && !pendingRecoveryReveal) {
          ownModal.classList.remove("open");
        }
      });
      document.getElementById("aquaCloseOwnAuthBtn").addEventListener("click", () => {
        if (pendingRecoveryReveal) {
          finalizePendingOwnSession();
        }
        ownModal.classList.remove("open");
      });
      bindOwnAuthHandlers("aquaWeb", true);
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
        '    <div id="vaultOwnPasswordSection" class="aqua-modal-section" style="display:none;">',
        '      <h4>Change Aqua Account Password</h4>',
        '      <div class="aqua-field-stack">',
        '        <input type="password" id="vaultCurPasswordInput" class="aqua-pin-input" placeholder="Current Password" autocomplete="current-password" />',
        '        <input type="password" id="vaultNewPasswordInput" class="aqua-pin-input" placeholder="New Password (8+ chars, letter + number)" autocomplete="new-password" />',
        '        <button type="button" class="icon-btn" id="vaultChangePasswordBtn" style="border-color:var(--cyan);color:var(--cyan);">Update Account Password</button>',
        '      </div>',
        '      <div id="vaultOwnPasswordMsg" style="margin-top:8px;font-size:0.8rem;color:var(--teal);"></div>',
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

  function showOwnFeedback(prefix, msg, isError) {
    const el = document.getElementById(prefix + "Feedback");
    if (!el) return;
    if (!msg) {
      el.style.display = "none";
      el.textContent = "";
      return;
    }
    el.style.display = "block";
    el.textContent = msg;
    el.style.background = isError ? "rgba(248,113,113,0.14)" : "rgba(52,211,153,0.14)";
    el.style.border = isError ? "1px solid rgba(248,113,113,0.45)" : "1px solid rgba(52,211,153,0.45)";
    el.style.color = isError ? "#fca5a5" : "#6ee7b7";
  }

  function refreshPasskeySignInVisibility(prefix) {
    const btn = document.getElementById(prefix + "PasskeySignInBtn");
    const idInput = document.getElementById(prefix + "SignInId");
    if (!btn || !idInput) return;
    const supported = Boolean(window.PublicKeyCredential && navigator.credentials && window.isSecureContext);
    if (!supported) {
      btn.style.display = "none";
      return;
    }
    const accounts = loadOwnAccountsMap();
    const acc = findOwnAccount(accounts, idInput.value) ||
      (Object.keys(accounts).length === 1 ? accounts[Object.keys(accounts)[0]] : null);
    const passkey = getPasskeyForOwnAccount(acc);
    if (acc && passkey) {
      btn.style.display = "inline-flex";
      btn.textContent = "Sign In with Device Passkey (" + acc.name + ")";
      btn.dataset.targetUid = acc.uid;
    } else {
      btn.style.display = "none";
      btn.dataset.targetUid = "";
    }
  }

  function renderSavedAccountChips(prefix) {
    const container = document.getElementById(prefix + "SavedChips");
    if (!container) return;
    container.innerHTML = "";
    const map = loadOwnAccountsMap();
    const list = Object.values(map);
    list.forEach((acc) => {
      if (!acc || !acc.identifier) return;
      const chip = document.createElement("button");
      chip.type = "button";
      chip.className = "icon-btn";
      chip.style.fontSize = "0.75rem";
      chip.textContent = acc.name + " (" + acc.identifier + ")";
      chip.addEventListener("click", () => {
        const input = document.getElementById(prefix + "SignInId");
        if (input) input.value = acc.identifier;
        refreshPasskeySignInVisibility(prefix);
      });
      container.appendChild(chip);
    });
    refreshPasskeySignInVisibility(prefix);
  }

  function switchOwnTab(prefix, tab) {
    activeOwnTab = tab;
    pendingRecoveryReveal = null;
    showOwnFeedback(prefix, "", false);
    const tabRow = document.getElementById(prefix + "TabRow");
    if (tabRow) {
      tabRow.style.display = "flex";
      tabRow.querySelectorAll(".aqua-tab-btn").forEach((btn) => {
        btn.classList.toggle("active", btn.getAttribute("data-own-tab") === tab);
      });
    }
    const signInPanel = document.getElementById(prefix + "SignInPanel");
    const regPanel = document.getElementById(prefix + "RegisterPanel");
    const recPanel = document.getElementById(prefix + "RecoverPanel");
    const revPanel = document.getElementById(prefix + "RecoveryRevealPanel");
    if (signInPanel) signInPanel.style.display = tab === "signin" ? "block" : "none";
    if (regPanel) regPanel.style.display = tab === "register" ? "block" : "none";
    if (recPanel) recPanel.style.display = tab === "recover" ? "block" : "none";
    if (revPanel) revPanel.style.display = "none";
    if (tab === "signin") renderSavedAccountChips(prefix);
  }

  function openOwnAuthModal(initialTab) {
    injectStylesAndUi();
    switchOwnTab("aquaWeb", initialTab || "signin");
    const modal = document.getElementById("aquaOwnAuthModal");
    if (modal) modal.classList.add("open");
  }

  function storeOwnSession(acc) {
    localStorage.setItem(USER_KEY, JSON.stringify({
      sub: acc.uid,
      aquaId: acc.aquaId,
      name: acc.name,
      email: acc.email,
      identifier: acc.identifier,
      picture: "",
      provider: "aqua_own",
      authSystem: "Aqua AI Own Auth"
    }));
  }

  function finalizePendingOwnSession() {
    if (!pendingRecoveryReveal) return;
    const acc = pendingRecoveryReveal.account;
    const modalRef = document.getElementById("aquaOwnAuthModal");
    pendingRecoveryReveal = null;
    storeOwnSession(acc);
    if (modalRef) modalRef.classList.remove("open");
    notifyPortalChanged();
  }

  function bindOwnAuthHandlers(prefix, closeModalOnSuccess) {
    const tabRow = document.getElementById(prefix + "TabRow");
    if (tabRow) {
      tabRow.querySelectorAll(".aqua-tab-btn").forEach((btn) => {
        btn.addEventListener("click", () => switchOwnTab(prefix, btn.getAttribute("data-own-tab")));
      });
    }

    const hostRoot = document.getElementById(prefix + "SignInPanel")?.parentElement;
    if (hostRoot) {
      hostRoot.querySelectorAll(".aqua-pw-toggle").forEach((toggleBtn) => {
        toggleBtn.addEventListener("click", () => {
          const targetId = toggleBtn.getAttribute("data-pw-target");
          const input = targetId ? document.getElementById(targetId) : null;
          if (!input) return;
          const nextType = input.type === "password" ? "text" : "password";
          input.type = nextType;
          toggleBtn.textContent = nextType === "password" ? "Show" : "Hide";
        });
      });

      hostRoot.querySelectorAll("[data-jump-tab]").forEach((jumpBtn) => {
        jumpBtn.addEventListener("click", () => {
          const targetTab = jumpBtn.getAttribute("data-jump-tab");
          if (targetTab === "recover") {
            const curId = document.getElementById(prefix + "SignInId")?.value || "";
            const recInput = document.getElementById(prefix + "RecId");
            if (recInput && curId) recInput.value = curId;
          }
          switchOwnTab(prefix, targetTab || "signin");
        });
      });
    }

    const signInIdInput = document.getElementById(prefix + "SignInId");
    if (signInIdInput) {
      signInIdInput.addEventListener("input", () => refreshPasskeySignInVisibility(prefix));
    }

    const signInBtn = document.getElementById(prefix + "SignInSubmit");
    if (signInBtn) {
      signInBtn.addEventListener("click", async () => {
        showOwnFeedback(prefix, "", false);
        const rawId = (document.getElementById(prefix + "SignInId").value || "").trim();
        const pw = document.getElementById(prefix + "SignInPw").value || "";
        if (!rawId || !pw) {
          showOwnFeedback(prefix, "Enter your email/@handle and password.", true);
          return;
        }
        const accounts = loadOwnAccountsMap();
        const acc = findOwnAccount(accounts, rawId);
        if (!acc) {
          showOwnFeedback(prefix, "No Aqua AI account found for that identifier.", true);
          return;
        }
        const now = Date.now();
        if (acc.cooldownUntilMs && now < acc.cooldownUntilMs) {
          const waitSec = Math.max(1, Math.ceil((acc.cooldownUntilMs - now) / 1000));
          showOwnFeedback(prefix, "Too many failed attempts. Try again in " + waitSec + "s.", true);
          return;
        }
        try {
          const candidateHash = await pbkdf2Hash(pw, fromBase64Url(acc.salt));
          if (constantTimeEqual(candidateHash, acc.passwordHash)) {
            acc.failedAttempts = 0;
            acc.cooldownUntilMs = 0;
            acc.lastSignInAtMs = now;
            accounts[acc.uid] = acc;
            saveOwnAccountsMap(accounts);
            document.getElementById(prefix + "SignInPw").value = "";
            storeOwnSession(acc);
            recordAudit("Signed In (Aqua Own Auth)", acc.identifier);
            if (closeModalOnSuccess) {
              document.getElementById("aquaOwnAuthModal")?.classList.remove("open");
            }
            notifyPortalChanged();
          } else {
            const fails = (acc.failedAttempts || 0) + 1;
            if (fails >= MAX_FAILED_ATTEMPTS) {
              acc.failedAttempts = 0;
              acc.cooldownUntilMs = now + COOLDOWN_MS;
              accounts[acc.uid] = acc;
              saveOwnAccountsMap(accounts);
              recordAudit("Aqua Sign-In Cooldown", acc.identifier + " locked for 30s");
              showOwnFeedback(prefix, "5 failed attempts. Account sign-in paused for 30 seconds.", true);
            } else {
              acc.failedAttempts = fails;
              accounts[acc.uid] = acc;
              saveOwnAccountsMap(accounts);
              showOwnFeedback(prefix, "Incorrect password (" + (MAX_FAILED_ATTEMPTS - fails) + " attempt(s) remaining).", true);
            }
          }
        } catch (err) {
          showOwnFeedback(prefix, err && err.message ? err.message : "Failed to verify credentials.", true);
        }
      });
    }

    const passkeySignInBtn = document.getElementById(prefix + "PasskeySignInBtn");
    if (passkeySignInBtn) {
      passkeySignInBtn.addEventListener("click", async () => {
        showOwnFeedback(prefix, "", false);
        const uid = passkeySignInBtn.dataset.targetUid;
        const accounts = loadOwnAccountsMap();
        const acc = uid ? accounts[uid] : null;
        const saved = getPasskeyForOwnAccount(acc);
        if (!acc || !saved || !window.PublicKeyCredential || !navigator.credentials) {
          showOwnFeedback(prefix, "No bound Device Passkey found for this account.", true);
          return;
        }
        const now = Date.now();
        if (acc.cooldownUntilMs && now < acc.cooldownUntilMs) {
          const waitSec = Math.max(1, Math.ceil((acc.cooldownUntilMs - now) / 1000));
          showOwnFeedback(prefix, "Sign-in paused for " + waitSec + "s.", true);
          return;
        }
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
            acc.failedAttempts = 0;
            acc.cooldownUntilMs = 0;
            acc.lastSignInAtMs = now;
            accounts[acc.uid] = acc;
            saveOwnAccountsMap(accounts);
            storeOwnSession(acc);
            recordAudit("Signed In via Device Passkey", acc.identifier);
            if (closeModalOnSuccess) {
              document.getElementById("aquaOwnAuthModal")?.classList.remove("open");
            }
            notifyPortalChanged();
          }
        } catch (err) {
          showOwnFeedback(prefix, "Passkey verification cancelled (" + (err && err.name ? err.name : "Error") + ").", true);
        }
      });
    }

    const regBtn = document.getElementById(prefix + "RegSubmit");
    if (regBtn) {
      regBtn.addEventListener("click", async () => {
        showOwnFeedback(prefix, "", false);
        const name = (document.getElementById(prefix + "RegName").value || "").trim().replace(/\s+/g, " ");
        const rawId = document.getElementById(prefix + "RegId").value || "";
        const pw = document.getElementById(prefix + "RegPw").value || "";
        const confirmPw = document.getElementById(prefix + "RegConfirm").value || "";
        const optionalPin = (document.getElementById(prefix + "RegOptionalPin")?.value || "").trim();

        if (name.length < 2 || name.length > 40) {
          showOwnFeedback(prefix, "Display name must be between 2 and 40 characters.", true);
          return;
        }
        const identifier = normalizeIdentifier(rawId);
        if (!identifier) {
          showOwnFeedback(prefix, "Enter a valid email address or @handle (3-24 chars).", true);
          return;
        }
        const pwErr = validatePasswordStrength(pw);
        if (pwErr) {
          showOwnFeedback(prefix, pwErr, true);
          return;
        }
        if (pw !== confirmPw) {
          showOwnFeedback(prefix, "Passwords do not match.", true);
          return;
        }
        if (optionalPin && !/^\d{6}$/.test(optionalPin)) {
          showOwnFeedback(prefix, "Optional Web Vault PIN must be exactly 6 digits.", true);
          return;
        }
        const accounts = loadOwnAccountsMap();
        if (findOwnAccount(accounts, identifier)) {
          showOwnFeedback(prefix, "An account already exists for " + identifier + ".", true);
          return;
        }
        try {
          const uid = await deriveOwnUid(identifier);
          const aquaId = await deriveAquaId(uid);
          const email = deriveEmailFromIdentifier(identifier);
          const pwSalt = new Uint8Array(16);
          window.crypto.getRandomValues(pwSalt);
          const passwordHash = await pbkdf2Hash(pw, pwSalt);

          const recoveryKey = generateRecoveryKey();
          const recSalt = new Uint8Array(16);
          window.crypto.getRandomValues(recSalt);
          const recoveryHash = await pbkdf2Hash(normalizeRecoveryKey(recoveryKey), recSalt);

          const record = {
            uid: uid,
            aquaId: aquaId,
            identifier: identifier,
            email: email,
            name: name,
            salt: toBase64Url(pwSalt),
            passwordHash: passwordHash,
            recoverySalt: toBase64Url(recSalt),
            recoveryHash: recoveryHash,
            iterations: 100000,
            failedAttempts: 0,
            cooldownUntilMs: 0,
            createdAtMs: Date.now(),
            lastSignInAtMs: Date.now()
          };
          accounts[uid] = record;
          saveOwnAccountsMap(accounts);

          if (/^\d{6}$/.test(optionalPin)) {
            const pinSalt = new Uint8Array(16);
            window.crypto.getRandomValues(pinSalt);
            const pinHash = await pbkdf2Hash(optionalPin, pinSalt);
            localStorage.setItem(VAULT_PIN_KEY, JSON.stringify({
              email: email,
              salt: toBase64Url(pinSalt),
              hash: pinHash,
              iterations: 100000
            }));
            localStorage.removeItem(VAULT_LOCKED_KEY);
          }

          recordAudit("Aqua Account Created", aquaId + " (" + identifier + ")");

          document.getElementById(prefix + "RegPw").value = "";
          document.getElementById(prefix + "RegConfirm").value = "";
          if (document.getElementById(prefix + "RegOptionalPin")) {
            document.getElementById(prefix + "RegOptionalPin").value = "";
          }
          pendingRecoveryReveal = { account: record, recoveryKey: recoveryKey };

          document.getElementById(prefix + "TabRow").style.display = "none";
          document.getElementById(prefix + "RegisterPanel").style.display = "none";
          document.getElementById(prefix + "RecoveryTitle").textContent = "Save Your One-Time Recovery Key";
          document.getElementById(prefix + "RecoveryKeyBox").textContent = recoveryKey;
          document.getElementById(prefix + "RecoveryRevealPanel").style.display = "block";
        } catch (err) {
          showOwnFeedback(prefix, err && err.message ? err.message : "Could not create account.", true);
        }
      });
    }

    const recBtn = document.getElementById(prefix + "RecSubmit");
    if (recBtn) {
      recBtn.addEventListener("click", async () => {
        showOwnFeedback(prefix, "", false);
        const rawId = (document.getElementById(prefix + "RecId").value || "").trim();
        const rawKey = document.getElementById(prefix + "RecKey").value || "";
        const newPw = document.getElementById(prefix + "RecNewPw").value || "";
        const accounts = loadOwnAccountsMap();
        const acc = findOwnAccount(accounts, rawId);
        if (!acc) {
          showOwnFeedback(prefix, "No Aqua AI account found for that identifier.", true);
          return;
        }
        const now = Date.now();
        if (acc.cooldownUntilMs && now < acc.cooldownUntilMs) {
          const waitSec = Math.max(1, Math.ceil((acc.cooldownUntilMs - now) / 1000));
          showOwnFeedback(prefix, "Recovery paused for " + waitSec + "s.", true);
          return;
        }
        const pwErr = validatePasswordStrength(newPw);
        if (pwErr) {
          showOwnFeedback(prefix, pwErr, true);
          return;
        }
        try {
          const candidateHash = await pbkdf2Hash(normalizeRecoveryKey(rawKey), fromBase64Url(acc.recoverySalt));
          if (!constantTimeEqual(candidateHash, acc.recoveryHash)) {
            const fails = (acc.failedAttempts || 0) + 1;
            if (fails >= MAX_FAILED_ATTEMPTS) {
              acc.failedAttempts = 0;
              acc.cooldownUntilMs = now + COOLDOWN_MS;
              accounts[acc.uid] = acc;
              saveOwnAccountsMap(accounts);
              showOwnFeedback(prefix, "5 failed recovery attempts. Locked for 30s.", true);
            } else {
              acc.failedAttempts = fails;
              accounts[acc.uid] = acc;
              saveOwnAccountsMap(accounts);
              showOwnFeedback(prefix, "Invalid recovery key (" + (MAX_FAILED_ATTEMPTS - fails) + " attempt(s) left).", true);
            }
            return;
          }
          const newSalt = new Uint8Array(16);
          window.crypto.getRandomValues(newSalt);
          acc.salt = toBase64Url(newSalt);
          acc.passwordHash = await pbkdf2Hash(newPw, newSalt);

          const nextKey = generateRecoveryKey();
          const nextRecSalt = new Uint8Array(16);
          window.crypto.getRandomValues(nextRecSalt);
          acc.recoverySalt = toBase64Url(nextRecSalt);
          acc.recoveryHash = await pbkdf2Hash(normalizeRecoveryKey(nextKey), nextRecSalt);
          acc.failedAttempts = 0;
          acc.cooldownUntilMs = 0;
          acc.lastSignInAtMs = now;
          accounts[acc.uid] = acc;
          saveOwnAccountsMap(accounts);
          recordAudit("Password Reset via Recovery Key", acc.identifier);

          document.getElementById(prefix + "RecKey").value = "";
          document.getElementById(prefix + "RecNewPw").value = "";
          pendingRecoveryReveal = { account: acc, recoveryKey: nextKey };
          document.getElementById(prefix + "TabRow").style.display = "none";
          document.getElementById(prefix + "RecoverPanel").style.display = "none";
          document.getElementById(prefix + "RecoveryTitle").textContent = "Password Reset & Rotated Recovery Key";
          document.getElementById(prefix + "RecoveryKeyBox").textContent = nextKey;
          document.getElementById(prefix + "RecoveryRevealPanel").style.display = "block";
        } catch (err) {
          showOwnFeedback(prefix, err && err.message ? err.message : "Recovery failed.", true);
        }
      });
    }

    const copyRecBtn = document.getElementById(prefix + "CopyRecoveryBtn");
    if (copyRecBtn) {
      copyRecBtn.addEventListener("click", () => {
        if (!pendingRecoveryReveal) return;
        if (navigator.clipboard && navigator.clipboard.writeText) {
          navigator.clipboard.writeText(pendingRecoveryReveal.recoveryKey).then(() => {
            copyRecBtn.textContent = "Copied!";
          }).catch(() => {});
        }
      });
    }

    const contRecBtn = document.getElementById(prefix + "ContinueRecoveryBtn");
    if (contRecBtn) {
      contRecBtn.addEventListener("click", () => {
        finalizePendingOwnSession();
        switchOwnTab(prefix, "signin");
      });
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
    const changePwBtn = document.getElementById("vaultChangePasswordBtn");

    if (changePwBtn) {
      changePwBtn.addEventListener("click", async () => {
        const user = getStoredUser();
        const msgEl = document.getElementById("vaultOwnPasswordMsg");
        const curPw = document.getElementById("vaultCurPasswordInput").value || "";
        const newPw = document.getElementById("vaultNewPasswordInput").value || "";
        if (!user || user.provider !== "aqua_own") return;
        const accounts = loadOwnAccountsMap();
        const acc = accounts[user.sub] || findOwnAccount(accounts, user.email);
        if (!acc) {
          msgEl.textContent = "Account password is managed inside your Aqua Android App.";
          return;
        }
        const pwErr = validatePasswordStrength(newPw);
        if (pwErr) {
          msgEl.textContent = pwErr;
          return;
        }
        try {
          const curHash = await pbkdf2Hash(curPw, fromBase64Url(acc.salt));
          if (!constantTimeEqual(curHash, acc.passwordHash)) {
            msgEl.textContent = "Current password is incorrect.";
            return;
          }
          const nextSalt = new Uint8Array(16);
          window.crypto.getRandomValues(nextSalt);
          acc.salt = toBase64Url(nextSalt);
          acc.passwordHash = await pbkdf2Hash(newPw, nextSalt);
          accounts[acc.uid] = acc;
          saveOwnAccountsMap(accounts);
          document.getElementById("vaultCurPasswordInput").value = "";
          document.getElementById("vaultNewPasswordInput").value = "";
          msgEl.textContent = "Aqua Account password updated (100k PBKDF2-HMAC-SHA256).";
          recordAudit("Aqua Password Changed", acc.identifier);
          refreshVaultModalContent();
        } catch (err) {
          msgEl.textContent = err && err.message ? err.message : "Failed to update password.";
        }
      });
    }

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
        const hash = await pbkdf2Hash(p1, salt);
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
        const computed = await pbkdf2Hash(candidate, fromBase64Url(cfg.salt));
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
            refreshPasskeySignInVisibility("aquaInline");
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
    document.getElementById("vaultEmail").textContent = user.identifier || user.email;
    document.getElementById("vaultChannel").textContent = user.authSystem || (user.provider === "aqua_own"
      ? "Aqua AI Own Auth"
      : (isNative ? "Aqua Android App (Firebase + Google)" : "Web Portal (Google Identity Services)"));
    document.getElementById("vaultAck").textContent = (ack && ack.email === user.email && ack.timestamp)
      ? ("Verified " + ack.timestamp)
      : "Pending Acknowledge";

    const pwSection = document.getElementById("vaultOwnPasswordSection");
    if (pwSection) {
      const accounts = loadOwnAccountsMap();
      const hasWebRecord = Boolean(user.provider === "aqua_own" && (accounts[user.sub] || findOwnAccount(accounts, user.email)));
      pwSection.style.display = hasWebRecord ? "block" : "none";
    }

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
    const ownAuthOpenBtn = document.getElementById("aquaOwnAuthOpenBtn");
    const idPill = document.getElementById("aquaIdPill");
    const srcPill = document.getElementById("aquaSourcePill");
    const lockPill = document.getElementById("aquaLockStatusPill");

    if (user) {
      if (signedOutEl) signedOutEl.style.display = "none";
      if (signedInEl) signedInEl.style.display = "flex";
      if (inlineMountEl) inlineMountEl.style.display = "none";
      if (nameEl) nameEl.textContent = user.name || "Aqua AI Account";
      if (emailEl) emailEl.textContent = user.identifier || user.email;
      if (avatarEl) {
        if (user.picture && /^https:\/\//i.test(user.picture)) {
          avatarEl.src = user.picture;
          avatarEl.style.display = "block";
        } else {
          avatarEl.style.display = "none";
        }
      }
      if (mountEl) mountEl.style.display = "none";
      if (ownAuthOpenBtn) ownAuthOpenBtn.style.display = "none";
      if (signOutBtn) signOutBtn.style.display = "inline-flex";
      if (vaultBtn) vaultBtn.style.display = "inline-flex";

      const isNative = Boolean(window.AquaAndroidPortal && typeof window.AquaAndroidPortal.requestNativeGoogleSignIn === "function");
      if (srcPill) {
        srcPill.textContent = user.provider === "aqua_own"
          ? "Aqua Own Auth"
          : (isNative ? "App Verified" : "Google Web Auth");
      }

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
      if (inlineMountEl) {
        inlineMountEl.style.display = "block";
        renderSavedAccountChips("aquaInline");
      }
      if (mountEl) mountEl.style.display = "block";
      if (ownAuthOpenBtn) {
        ownAuthOpenBtn.style.display = inlineMountEl ? "none" : "inline-flex";
      }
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
    btn.textContent = "G  Sign in with Google";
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

  window.__aquaOpenOwnAuthModal = openOwnAuthModal;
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
    if ([USER_KEY, ACK_KEY, VAULT_PIN_KEY, VAULT_LOCKED_KEY, PASSKEY_KEY, OWN_ACCOUNTS_KEY].includes(e.key)) {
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
        note.textContent = "Open HTTPS portal or Aqua App for Google Sign-In";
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
                picture: payload.picture || "",
                provider: "google",
                authSystem: "Aqua AI Identity • Google Web Auth"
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
