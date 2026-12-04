// LFC Exam iOS & iPadOS Safe Exam PWA + SEB Integration Engine (v1.1)
// 100% cryptographically compatible with LFC Exam Android v1.0 & v1.1 (CryptoAuthEngine.kt)

const STORAGE_KEY = 'lfc_exam_ios_state_v1_1';
const TOTP_WINDOW_SECONDS = 300;
const EXIT_QR_PREFIX = 'EXG_EXIT:';
const CONFIG_QR_PREFIX = 'EXG_CFG:';
const FOCUS_LOSS_DEBOUNCE_MS = 2000;

const defaultState = {
  sharedSecretKey: 'LFC-EXAM-EDU-2026',
  adminPin: '020717',
  profiles: [
    {
      id: 1,
      name: 'LMS Moodle LFC.Edu',
      examUrl: 'https://s.id/link_edu',
      isActive: true
    }
  ],
  violations: [],
  // Persistent exam & lockdown session state (survives tab close, swipe away, and page reload!)
  activeExamSession: false,
  persistentLockdown: null
};

let appState = loadState();
let isExamActive = Boolean(appState.activeExamSession);
let isLockdownActive = Boolean(appState.persistentLockdown);
let isProctorVerifiedInLockdown = false;
let focusDebounceTimer = null;
let suppressFocusUntilMs = 0;

// Web Audio API Dual-Tone Siren (880Hz / 1320Hz alternating)
let audioCtx = null;
let sirenOsc = null;
let sirenGain = null;
let sirenInterval = null;

// Camera QR Scanner state
let activeQrMode = null;
let qrStream = null;
let qrScanInterval = null;

function loadState() {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) return structuredClone(defaultState);
    const parsed = JSON.parse(raw);
    return {
      sharedSecretKey: parsed.sharedSecretKey || defaultState.sharedSecretKey,
      adminPin: parsed.adminPin || defaultState.adminPin,
      profiles: Array.isArray(parsed.profiles) && parsed.profiles.length > 0
        ? parsed.profiles
        : defaultState.profiles,
      violations: Array.isArray(parsed.violations) ? parsed.violations : [],
      activeExamSession: Boolean(parsed.activeExamSession),
      persistentLockdown: parsed.persistentLockdown || null
    };
  } catch (e) {
    return structuredClone(defaultState);
  }
}

function saveState() {
  localStorage.setItem(STORAGE_KEY, JSON.stringify(appState));
  renderUI();
}

function getActiveProfile() {
  return appState.profiles.find((p) => p.isActive) || appState.profiles[0];
}

function isRunningAsStandalonePwa() {
  return (
    window.navigator.standalone === true ||
    window.matchMedia('(display-mode: standalone)').matches
  );
}

// --- Cryptographic TOTP & QR Engine (Identical to Android CryptoAuthEngine.kt v1.0 & v1.1) ---
async function hmacSha256(secretKey, dataBytes) {
  const enc = new TextEncoder();
  const key = await crypto.subtle.importKey(
    'raw',
    enc.encode(secretKey),
    { name: 'HMAC', hash: 'SHA-256' },
    false,
    ['sign']
  );
  const sig = await crypto.subtle.sign('HMAC', key, dataBytes);
  return new Uint8Array(sig);
}

async function computeTotpForWindow(secretKey, windowIndex) {
  const buf = new ArrayBuffer(8);
  const view = new DataView(buf);
  const high = Math.floor(windowIndex / 0x100000000);
  const low = windowIndex >>> 0;
  view.setUint32(0, high, false);
  view.setUint32(4, low, false);

  const hash = await hmacSha256(secretKey, new Uint8Array(buf));
  const offset = hash[hash.length - 1] & 0x0f;
  const binary =
    ((hash[offset] & 0x7f) << 24) |
    ((hash[offset + 1] & 0xff) << 16) |
    ((hash[offset + 2] & 0xff) << 8) |
    (hash[offset + 3] & 0xff);
  const otp = binary % 1000000;
  return String(otp).padStart(6, '0');
}

async function computeShortSignature(secretKey, text) {
  const enc = new TextEncoder();
  const hash = await hmacSha256(secretKey, enc.encode(text));
  return Array.from(hash.slice(0, 4))
    .map((b) => b.toString(16).padStart(2, '0'))
    .join('');
}

async function verifyProctorCodeOrQr(inputRaw) {
  const cleaned = (inputRaw || '').trim();
  if (!cleaned) return false;

  // 1. Static Master Proctor PIN (020717 or custom adminPin)
  if (cleaned === appState.adminPin) return true;

  const nowSec = Math.floor(Date.now() / 1000);
  const currentWindow = Math.floor(nowSec / TOTP_WINDOW_SECONDS);

  // 2. EXG_EXIT:<pin>|<windowIdx>|<sig> QR payload from Android Proctor (v1.0 & v1.1)
  if (cleaned.startsWith(EXIT_QR_PREFIX)) {
    const parts = cleaned.slice(EXIT_QR_PREFIX.length).split('|');
    if (parts.length >= 3) {
      const pin = parts[0];
      const winIdx = parseInt(parts[1], 10);
      const sig = parts[2];
      if (!isNaN(winIdx) && Math.abs(currentWindow - winIdx) <= 1) {
        const expectedPin = await computeTotpForWindow(appState.sharedSecretKey, winIdx);
        const expectedSig = await computeShortSignature(
          appState.sharedSecretKey,
          `EXIT:${pin}:${winIdx}`
        );
        if (pin === expectedPin && sig === expectedSig) return true;
      }
    }
  }

  // 3. 6-digit Dynamic TOTP PIN (+/- 1 window tolerance)
  if (/^\d{6}$/.test(cleaned)) {
    for (let offset = -1; offset <= 1; offset++) {
      const candidate = await computeTotpForWindow(
        appState.sharedSecretKey,
        currentWindow + offset
      );
      if (cleaned === candidate) return true;
    }
  }

  return false;
}

function parseConfigQrPayload(rawQr) {
  const trimmed = (rawQr || '').trim();
  if (trimmed.startsWith(CONFIG_QR_PREFIX)) {
    try {
      const b64 = trimmed
        .slice(CONFIG_QR_PREFIX.length)
        .replace(/-/g, '+')
        .replace(/_/g, '/');
      const jsonStr = decodeURIComponent(
        Array.prototype.map
          .call(atob(b64), (c) => '%' + ('00' + c.charCodeAt(0).toString(16)).slice(-2))
          .join('')
      );
      const obj = JSON.parse(jsonStr);
      if (!obj.u) return null;
      return {
        profileName: obj.n || 'Ujian LFC.Edu',
        examUrl: normalizeUrl(obj.u),
        sharedSecret: obj.s || ''
      };
    } catch (e) {
      return null;
    }
  }
  if (/^(https?:\/\/|s\.id\/)/i.test(trimmed)) {
    return {
      profileName: 'Ujian LFC.Edu',
      examUrl: normalizeUrl(trimmed),
      sharedSecret: ''
    };
  }
  return null;
}

function normalizeUrl(raw) {
  const t = (raw || '').trim();
  if (!t) return 'https://s.id/link_edu';
  if (/^https?:\/\//i.test(t)) return t;
  return 'https://' + t;
}

// --- Safe Exam Browser (SEB iOS) Launcher via sebs:// Protocol ---
function launchInSafeExamBrowser() {
  if (!navigator.onLine) {
    showToast('Offline — aktifkan Wi-Fi atau data seluler terlebih dahulu.');
    return;
  }
  const active = getActiveProfile();
  // Construct absolute URL to LFC-Exam-iOS.seb hosted on the same HTTPS origin (e.g. fradika5.github.io/EXAM/LFC-Exam-iOS.seb)
  const sebUrlObj = new URL('./LFC-Exam-iOS.seb', window.location.href);
  sebUrlObj.searchParams.set('u', active.examUrl);
  sebUrlObj.searchParams.set('n', active.name);
  sebUrlObj.searchParams.set('s', appState.sharedSecretKey);
  const sebsDeepLink = sebUrlObj.href.replace(/^https?:\/\//i, 'sebs://');
  showToast('Membuka Safe Exam Browser (SEB iOS)...');
  window.location.href = sebsDeepLink;
}

// --- Web Audio API Dual-Tone Siren ---
function unlockAudioContext() {
  if (!audioCtx) {
    const AudioContextClass = window.AudioContext || window.webkitAudioContext;
    if (AudioContextClass) {
      audioCtx = new AudioContextClass();
    }
  }
  if (audioCtx && audioCtx.state === 'suspended') {
    audioCtx.resume();
  }
}

function ensureSirenAudibleOnTouch() {
  if (isLockdownActive && !isProctorVerifiedInLockdown) {
    startSiren();
  }
}

function startSiren() {
  unlockAudioContext();
  if (!audioCtx) return;
  stopSiren();

  try {
    sirenOsc = audioCtx.createOscillator();
    sirenGain = audioCtx.createGain();
    sirenOsc.type = 'sawtooth';
    sirenOsc.frequency.setValueAtTime(880, audioCtx.currentTime);
    sirenGain.gain.setValueAtTime(1.0, audioCtx.currentTime);

    sirenOsc.connect(sirenGain);
    sirenGain.connect(audioCtx.destination);
    sirenOsc.start();

    let highTone = false;
    sirenInterval = setInterval(() => {
      if (sirenOsc && audioCtx) {
        highTone = !highTone;
        sirenOsc.frequency.setValueAtTime(highTone ? 1320 : 880, audioCtx.currentTime);
      }
      if (navigator.vibrate) {
        navigator.vibrate([300, 100, 300]);
      }
    }, 360);
  } catch (e) {
    console.warn('Siren audio error:', e);
  }
}

function stopSiren() {
  if (sirenInterval) {
    clearInterval(sirenInterval);
    sirenInterval = null;
  }
  if (sirenOsc) {
    try {
      sirenOsc.stop();
      sirenOsc.disconnect();
    } catch (e) {}
    sirenOsc = null;
  }
  if (sirenGain) {
    try {
      sirenGain.disconnect();
    } catch (e) {}
    sirenGain = null;
  }
}

// --- Browser Back-Button History Trap ---
function armBrowserBackTrap() {
  try {
    for (let i = 0; i < 4; i++) {
      window.history.pushState({ lfcExamLocked: true }, '', window.location.href);
    }
  } catch (e) {}
}

window.addEventListener('popstate', () => {
  if (isExamActive || isLockdownActive) {
    armBrowserBackTrap();
    triggerViolation(
      'FORCE_BACK_NAVIGATION',
      'Siswa menekan tombol Back (<) browser saat sesi ujian terkunci berlangsung.'
    );
  }
});

// --- Exam Session & Anti-Cheat Watchdogs ---
function startExamSessionPwa() {
  if (!navigator.onLine) {
    showToast('Offline — aktifkan Wi-Fi atau data seluler terlebih dahulu.');
    return;
  }
  // If opened inside regular Safari tab (with tab bar & + New Tab button visible), prompt for SEB or Home Screen PWA!
  if (!isRunningAsStandalonePwa()) {
    document.getElementById('require-pwa-modal').classList.remove('hidden');
    return;
  }
  forceStartPwaWithStrictWatchdog();
}

function forceStartPwaWithStrictWatchdog() {
  unlockAudioContext();
  const profile = getActiveProfile();
  isExamActive = true;
  isLockdownActive = false;
  isProctorVerifiedInLockdown = false;
  appState.activeExamSession = true;
  appState.persistentLockdown = null;
  saveState();

  suppressFocusUntilMs = Date.now() + 3500;
  armBrowserBackTrap();

  document.getElementById('lobby-screen').classList.add('hidden');
  document.getElementById('proctor-hub-screen').classList.add('hidden');
  document.getElementById('exam-screen').classList.remove('hidden');

  try {
    const u = new URL(profile.examUrl);
    document.getElementById('exam-host-badge').textContent = u.hostname;
  } catch (e) {
    document.getElementById('exam-host-badge').textContent = profile.examUrl;
  }

  const iframe = document.getElementById('exam-iframe');
  iframe.src = profile.examUrl;
}

function openMoodleDirectWindow() {
  // Launches SEB iOS directly so Moodle opens in full native WebKit without blank iframe restrictions
  launchInSafeExamBrowser();
}

function reloadExamFrame() {
  const profile = getActiveProfile();
  const iframe = document.getElementById('exam-iframe');
  iframe.src = 'about:blank';
  setTimeout(() => {
    iframe.src = profile.examUrl;
  }, 120);
}

function triggerViolation(type, detail) {
  if (!isExamActive && !isLockdownActive) return;
  if (focusDebounceTimer) {
    clearTimeout(focusDebounceTimer);
    focusDebounceTimer = null;
  }

  startSiren();

  const violationRecord = {
    id: Date.now(),
    type,
    detail,
    timestamp: new Date().toLocaleString('id-ID')
  };

  if (!isLockdownActive) {
    appState.violations.unshift(violationRecord);
  }

  isLockdownActive = true;
  isProctorVerifiedInLockdown = false;
  appState.activeExamSession = true;
  appState.persistentLockdown = violationRecord;
  saveState();

  // Reset exam iframe session immediately
  const iframe = document.getElementById('exam-iframe');
  if (iframe) iframe.src = 'about:blank';

  renderLockdownOverlay(violationRecord);
}

function renderLockdownOverlay(record) {
  document.getElementById('lockdown-type-badge').textContent = record.type;
  document.getElementById('lockdown-detail-text').textContent =
    record.detail +
    ' (Kunci pelanggaran ini bersifat permanen—menutup tab atau me-refresh halaman tidak akan membuka kunci tanpa Kode Pengawas).';
  document.getElementById('lockdown-count-badge').textContent =
    `Total Pelanggaran Tercatat di Perangkat Ini: ${appState.violations.length}`;
  document.getElementById('lockdown-pin-input').value = '';
  document.getElementById('lockdown-auth-error').classList.add('hidden');
  document.getElementById('lockdown-auth-section').classList.remove('hidden');
  document.getElementById('lockdown-verified-actions').classList.add('hidden');
  document.getElementById('lockdown-overlay').classList.remove('hidden');
}

async function verifyLockdownProctorPin() {
  const pin = document.getElementById('lockdown-pin-input').value;
  const ok = await verifyProctorCodeOrQr(pin);
  if (ok) {
    stopSiren();
    isProctorVerifiedInLockdown = true;
    appState.persistentLockdown = null;
    saveState();
    document.getElementById('lockdown-auth-section').classList.add('hidden');
    document.getElementById('lockdown-verified-actions').classList.remove('hidden');
  } else {
    const errEl = document.getElementById('lockdown-auth-error');
    errEl.textContent = 'Kode/PIN pengawas salah atau sudah kedaluwarsa.';
    errEl.classList.remove('hidden');
  }
}

function resumeExamAfterLockdown() {
  if (!isProctorVerifiedInLockdown) return;
  isLockdownActive = false;
  isProctorVerifiedInLockdown = false;
  isExamActive = true;
  appState.activeExamSession = true;
  appState.persistentLockdown = null;
  saveState();

  suppressFocusUntilMs = Date.now() + 3500;
  document.getElementById('lockdown-overlay').classList.add('hidden');
  document.getElementById('lobby-screen').classList.add('hidden');
  document.getElementById('exam-screen').classList.remove('hidden');
  reloadExamFrame();
}

function finishExamToLobby() {
  stopSiren();
  isExamActive = false;
  isLockdownActive = false;
  isProctorVerifiedInLockdown = false;
  appState.activeExamSession = false;
  appState.persistentLockdown = null;
  saveState();

  if (focusDebounceTimer) {
    clearTimeout(focusDebounceTimer);
    focusDebounceTimer = null;
  }

  document.getElementById('exam-iframe').src = 'about:blank';
  document.getElementById('lockdown-overlay').classList.add('hidden');
  document.getElementById('exam-screen').classList.add('hidden');
  closeModal('proctor-exit-modal');
  document.getElementById('lobby-screen').classList.remove('hidden');

  renderUI();
  showToast('Sesi ujian diakhiri dengan otorisasi pengawas.');
}

// --- Restore Persistent Lockdown on Page Load / Tab Re-open ---
function checkPersistentLockdownOnBoot() {
  if (appState.persistentLockdown) {
    isExamActive = true;
    isLockdownActive = true;
    armBrowserBackTrap();
    renderLockdownOverlay(appState.persistentLockdown);
    startSiren();
  } else if (appState.activeExamSession) {
    // Student closed or refreshed the exam tab mid-exam without proctor authorization!
    isExamActive = true;
    armBrowserBackTrap();
    triggerViolation(
      'TAB_CLOSED_OR_RELOADED',
      'Siswa menutup tab ujian, menggeser tab, atau memuat ulang alamat web tanpa izin pengawas.'
    );
  }
}

// --- Event Listeners for iOS Anti-Cheat ---
document.addEventListener('visibilitychange', () => {
  if (!isExamActive) return;
  if (Date.now() < suppressFocusUntilMs) return;
  if (document.hidden) {
    triggerViolation(
      'APP_OR_TAB_SWITCH',
      'Siswa membuka daftar tab Safari, berpindah tab, atau keluar ke aplikasi lain saat ujian berlangsung.'
    );
  }
});

window.addEventListener('pagehide', () => {
  if (isExamActive && !isLockdownActive) {
    triggerViolation(
      'TAB_SWIPED_OR_CLOSED',
      'Siswa menutup atau meninggalkan tab ujian tanpa otorisasi pengawas.'
    );
  }
});

window.addEventListener('blur', () => {
  if (!isExamActive || isLockdownActive) return;
  if (Date.now() < suppressFocusUntilMs) return;
  if (document.activeElement && document.activeElement.id === 'exam-iframe') {
    return;
  }
  if (focusDebounceTimer) clearTimeout(focusDebounceTimer);
  focusDebounceTimer = setTimeout(() => {
    if (
      isExamActive &&
      !isLockdownActive &&
      !document.hasFocus() &&
      (!document.activeElement || document.activeElement.id !== 'exam-iframe')
    ) {
      triggerViolation(
        'FOCUS_LOST_OVERLAY',
        'Fokus layar hilang (> 2 detik). Terdeteksi menu tab Safari, Control Center, atau aplikasi lain.'
      );
    }
  }, FOCUS_LOSS_DEBOUNCE_MS);
});

window.addEventListener('focus', () => {
  if (focusDebounceTimer) {
    clearTimeout(focusDebounceTimer);
    focusDebounceTimer = null;
  }
});

['copy', 'cut', 'paste', 'contextmenu'].forEach((evt) => {
  document.addEventListener(evt, (e) => {
    if (isExamActive) {
      e.preventDefault();
    }
  });
});

// --- Front-Page Clear Violation Logs with Proctor Auth ---
function openClearLogsAuthModal() {
  const preview = document.getElementById('clear-logs-preview');
  const top3 = appState.violations.slice(0, 3);
  preview.innerHTML =
    '<strong>Ringkasan Pelanggaran Terbaru:</strong><br/>' +
    top3.map((v, idx) => `${idx + 1}. [${v.type}] ${v.detail}`).join('<br/>') +
    (appState.violations.length > 3
      ? `<br/>+ ${appState.violations.length - 3} pelanggaran lainnya`
      : '');
  document.getElementById('clear-logs-pin-input').value = '';
  document.getElementById('clear-logs-error').classList.add('hidden');
  document.getElementById('clear-logs-modal').classList.remove('hidden');
}

async function submitClearLogsWithPin() {
  const pin = document.getElementById('clear-logs-pin-input').value;
  const valid = await verifyProctorCodeOrQr(pin);
  if (valid) {
    appState.violations = [];
    appState.persistentLockdown = null;
    appState.activeExamSession = false;
    saveState();
    closeModal('clear-logs-modal');
    showToast('Log pelanggaran berhasil dihapus dengan kode pengawas.');
  } else {
    const err = document.getElementById('clear-logs-error');
    err.textContent = 'Kode pengawas salah atau sudah kedaluwarsa.';
    err.classList.remove('hidden');
  }
}

// --- Voluntary Proctor Exit Modal ---
function openProctorExitModal() {
  document.getElementById('proctor-exit-pin-input').value = '';
  document.getElementById('proctor-exit-error').classList.add('hidden');
  document.getElementById('proctor-exit-modal').classList.remove('hidden');
}

async function submitProctorExitPin() {
  const pin = document.getElementById('proctor-exit-pin-input').value;
  const valid = await verifyProctorCodeOrQr(pin);
  if (valid) {
    finishExamToLobby();
  } else {
    const err = document.getElementById('proctor-exit-error');
    err.textContent = 'PIN pengawas salah atau sudah kedaluwarsa.';
    err.classList.remove('hidden');
  }
}

// --- Admin Login & Proctor Hub ---
function openAdminLoginModal() {
  document.getElementById('admin-login-input').value = '';
  document.getElementById('admin-login-error').classList.add('hidden');
  document.getElementById('admin-login-modal').classList.remove('hidden');
}

async function submitAdminLogin() {
  const pin = document.getElementById('admin-login-input').value.trim();
  const valid = await verifyProctorCodeOrQr(pin);
  if (valid) {
    closeModal('admin-login-modal');
    document.getElementById('lobby-screen').classList.add('hidden');
    document.getElementById('proctor-hub-screen').classList.remove('hidden');
    document.getElementById('hub-secret-input').value = appState.sharedSecretKey;
    renderUI();
  } else {
    const err = document.getElementById('admin-login-error');
    err.textContent = 'PIN Pengawas yang dimasukkan salah.';
    err.classList.remove('hidden');
  }
}

function closeProctorHub() {
  document.getElementById('proctor-hub-screen').classList.add('hidden');
  document.getElementById('lobby-screen').classList.remove('hidden');
  renderUI();
}

function addExamProfileFromHub() {
  const name = document.getElementById('new-profile-name').value.trim() || 'Ujian Moodle';
  const url = normalizeUrl(document.getElementById('new-profile-url').value);
  appState.profiles.forEach((p) => (p.isActive = false));
  appState.profiles.push({
    id: Date.now(),
    name,
    examUrl: url,
    isActive: true
  });
  document.getElementById('new-profile-name').value = '';
  document.getElementById('new-profile-url').value = '';
  saveState();
  showToast(`Profil '${name}' disimpan dan diaktifkan.`);
}

function selectProfile(id) {
  appState.profiles.forEach((p) => {
    p.isActive = p.id === id;
  });
  saveState();
}

function deleteProfile(id) {
  if (appState.profiles.length <= 1) return;
  appState.profiles = appState.profiles.filter((p) => p.id !== id);
  if (!appState.profiles.some((p) => p.isActive)) {
    appState.profiles[0].isActive = true;
  }
  saveState();
}

function saveSecretFromHub() {
  const val = document.getElementById('hub-secret-input').value.trim().toUpperCase();
  if (val.length < 6) {
    showToast('Secret Key minimal 6 karakter.');
    return;
  }
  appState.sharedSecretKey = val;
  saveState();
  showToast('Secret Key TOTP disimpan.');
}

function changeAdminPinFromHub() {
  const val = document.getElementById('hub-new-pin-input').value.trim();
  if (val.length < 4) {
    showToast('PIN Pengawas minimal 4 digit.');
    return;
  }
  appState.adminPin = val;
  document.getElementById('hub-new-pin-input').value = '';
  saveState();
  showToast('PIN Pengawas berhasil diperbarui.');
}

function clearAllLogsDirect() {
  appState.violations = [];
  appState.persistentLockdown = null;
  appState.activeExamSession = false;
  saveState();
  showToast('Seluruh log pelanggaran telah dibersihkan.');
}

// --- QR Scanner (iOS Camera + Manual Fallback) ---
async function openQrScanner(mode) {
  activeQrMode = mode;
  suppressFocusUntilMs = Date.now() + 15000;
  document.getElementById('qr-manual-input').value = '';
  document.getElementById('qr-scanner-modal').classList.remove('hidden');

  const video = document.getElementById('qr-video');
  try {
    qrStream = await navigator.mediaDevices.getUserMedia({
      video: { facingMode: 'environment' }
    });
    video.srcObject = qrStream;
    await video.play();

    if ('BarcodeDetector' in window) {
      const detector = new BarcodeDetector({ formats: ['qr_code'] });
      qrScanInterval = setInterval(async () => {
        try {
          const codes = await detector.detect(video);
          if (codes && codes.length > 0 && codes[0].rawValue) {
            handleQrPayload(codes[0].rawValue);
          }
        } catch (e) {}
      }, 450);
    }
  } catch (err) {
    console.warn('Camera preview unavailable, use manual payload input:', err);
  }
}

function closeQrScanner() {
  if (qrScanInterval) {
    clearInterval(qrScanInterval);
    qrScanInterval = null;
  }
  if (qrStream) {
    qrStream.getTracks().forEach((t) => t.stop());
    qrStream = null;
  }
  document.getElementById('qr-scanner-modal').classList.add('hidden');
}

function submitManualQrPayload() {
  const val = document.getElementById('qr-manual-input').value.trim();
  if (val) {
    handleQrPayload(val);
  }
}

async function handleQrPayload(rawContent) {
  const mode = activeQrMode;
  closeQrScanner();

  if (mode === 'CONFIG') {
    const parsed = parseConfigQrPayload(rawContent);
    if (!parsed) {
      showToast('QR tidak dikenali sebagai konfigurasi LFC Exam.');
      return;
    }
    if (parsed.sharedSecret) {
      appState.sharedSecretKey = parsed.sharedSecret;
    }
    appState.profiles.forEach((p) => (p.isActive = false));
    appState.profiles.push({
      id: Date.now(),
      name: parsed.profileName,
      examUrl: parsed.examUrl,
      isActive: true
    });
    saveState();
    showToast(`Konfigurasi diperbarui: ${parsed.profileName}`);
  } else if (mode === 'CLEAR_LOGS') {
    const ok = await verifyProctorCodeOrQr(rawContent);
    if (ok) {
      appState.violations = [];
      appState.persistentLockdown = null;
      appState.activeExamSession = false;
      saveState();
      closeModal('clear-logs-modal');
      showToast('Log pelanggaran berhasil dihapus dengan QR Pengawas.');
    } else {
      showToast('QR Pengawas tidak valid atau kedaluwarsa.');
    }
  } else if (mode === 'EXIT') {
    const ok = await verifyProctorCodeOrQr(rawContent);
    if (ok) {
      finishExamToLobby();
    } else {
      showToast('QR Keluar Pengawas tidak valid atau kedaluwarsa.');
    }
  } else if (mode === 'LOCKDOWN') {
    const ok = await verifyProctorCodeOrQr(rawContent);
    if (ok) {
      stopSiren();
      isProctorVerifiedInLockdown = true;
      appState.persistentLockdown = null;
      saveState();
      document.getElementById('lockdown-auth-section').classList.add('hidden');
      document.getElementById('lockdown-verified-actions').classList.remove('hidden');
    } else {
      showToast('QR Pengawas tidak valid atau kedaluwarsa.');
    }
  }
}

function openGuidedAccessModal() {
  document.getElementById('guided-access-modal').classList.remove('hidden');
}

function closeModal(id) {
  document.getElementById(id).classList.add('hidden');
}

function showToast(msg) {
  const t = document.getElementById('toast');
  t.textContent = msg;
  t.classList.remove('hidden');
  setTimeout(() => {
    t.classList.add('hidden');
  }, 3500);
}

// --- Live 1-Second TOTP Heartbeat & UI Renderer ---
async function updateLiveTotp() {
  const nowSec = Math.floor(Date.now() / 1000);
  const winIdx = Math.floor(nowSec / TOTP_WINDOW_SECONDS);
  const rem = TOTP_WINDOW_SECONDS - (nowSec % TOTP_WINDOW_SECONDS);
  const code = await computeTotpForWindow(appState.sharedSecretKey, winIdx);
  const codeEl = document.getElementById('proctor-totp-code');
  const timerEl = document.getElementById('proctor-totp-timer');
  if (codeEl) codeEl.textContent = code;
  if (timerEl) {
    timerEl.textContent = `Berlaku ${rem} detik lagi • Sinkron dengan LFC Exam Android (v1.0 & v1.1)`;
  }
}

function renderUI() {
  const active = getActiveProfile();
  document.getElementById('active-profile-name').textContent = active.name;
  document.getElementById('active-profile-url').textContent = active.examUrl;

  // Online check
  const online = navigator.onLine;
  const netIcon = document.getElementById('net-status-icon');
  const netSub = document.getElementById('net-status-sub');
  netIcon.className = 'check-icon ' + (online ? 'check-pass' : 'check-fail');
  netIcon.textContent = online ? '✓' : '✕';
  netSub.textContent = online
    ? 'Terhubung — siap mengakses Moodle'
    : 'Offline — aktifkan Wi-Fi atau data seluler';
  document.getElementById('start-seb-btn').disabled = !online;
  document.getElementById('start-pwa-btn').disabled = !online;

  // Standalone PWA check on iOS
  const isStandalone = isRunningAsStandalonePwa();
  const pwaIcon = document.getElementById('pwa-status-icon');
  const pwaSub = document.getElementById('pwa-status-sub');
  pwaIcon.className = 'check-icon ' + (isStandalone ? 'check-pass' : 'check-warn');
  pwaIcon.textContent = isStandalone ? '✓' : '!';
  pwaSub.textContent = isStandalone
    ? 'Aktif — menu tab Safari telah dihilangkan (Standalone Mode)'
    : 'Ketuk Share di Safari → "Add to Home Screen" untuk menghilangkan menu tab';

  // Profile chips on Lobby
  const selectorWrap = document.getElementById('profile-selector-wrap');
  const chipsContainer = document.getElementById('profile-chips');
  if (appState.profiles.length > 1) {
    selectorWrap.classList.remove('hidden');
    chipsContainer.innerHTML = appState.profiles
      .map(
        (p) =>
          `<button class="chip ${p.isActive ? 'active' : ''}" onclick="selectProfile(${p.id})">${p.name}</button>`
      )
      .join('');
  } else {
    selectorWrap.classList.add('hidden');
  }

  // Front-page Violation Summary Strip
  const vStrip = document.getElementById('lobby-violation-strip');
  if (appState.violations.length > 0) {
    vStrip.classList.remove('hidden');
    document.getElementById('lobby-violation-count').textContent =
      `${appState.violations.length} Pelanggaran Tercatat Lokal`;
    document.getElementById('lobby-violation-latest').textContent =
      `Terakhir: ${appState.violations[0].detail}`;
  } else {
    vStrip.classList.add('hidden');
  }

  // Proctor Hub profile list
  const hubProfiles = document.getElementById('hub-profile-list');
  if (hubProfiles) {
    hubProfiles.innerHTML = appState.profiles
      .map(
        (p) => `
        <div style="display:flex;align-items:center;justify-content:space-between;padding:10px;border:1px solid var(--border);border-radius:12px;">
          <div>
            <div style="font-weight:700;font-size:0.88rem;">${p.name} ${p.isActive ? '✅' : ''}</div>
            <div style="font-size:0.75rem;color:var(--text-muted);">${p.examUrl}</div>
          </div>
          <div style="display:flex;gap:6px;">
            ${!p.isActive ? `<button class="btn-outline" style="padding:6px 10px;font-size:0.75rem;" onclick="selectProfile(${p.id})">Aktifkan</button>` : ''}
            ${appState.profiles.length > 1 ? `<button class="btn-danger" style="padding:6px 10px;font-size:0.75rem;" onclick="deleteProfile(${p.id})">Hapus</button>` : ''}
          </div>
        </div>`
      )
      .join('');
  }

  // Proctor Hub violation list
  const hubViolations = document.getElementById('hub-violation-list');
  if (hubViolations) {
    if (appState.violations.length === 0) {
      hubViolations.innerHTML = '<div style="color:var(--text-muted);">Belum ada pelanggaran tercatat.</div>';
    } else {
      hubViolations.innerHTML = appState.violations
        .map(
          (v) => `
          <div style="padding:10px;background:var(--crimson-container);color:var(--on-crimson-container);border-radius:10px;">
            <div style="font-weight:700;">[${v.type}] • ${v.timestamp}</div>
            <div>${v.detail}</div>
          </div>`
        )
        .join('');
    }
  }
}

window.addEventListener('online', renderUI);
window.addEventListener('offline', renderUI);

if ('serviceWorker' in navigator) {
  window.addEventListener('load', () => {
    navigator.serviceWorker.register('./sw.js').catch(() => {});
  });
}

renderUI();
checkPersistentLockdownOnBoot();
updateLiveTotp();
setInterval(updateLiveTotp, 1000);
