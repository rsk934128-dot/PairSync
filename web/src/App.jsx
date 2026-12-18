import React, { useEffect, useMemo, useState } from "react";
import {
  getRedirectResult,
  onAuthStateChanged,
  signInWithPopup,
  signInWithRedirect,
  signOut,
} from "firebase/auth";
import {
  addDoc,
  collection,
  doc,
  getDoc,
  onSnapshot,
  query,
  serverTimestamp,
  setDoc,
  Timestamp,
  updateDoc,
  where,
} from "firebase/firestore";
import { QRCodeSVG } from "qrcode.react";
import {
  Camera,
  CheckCircle2,
  Fingerprint,
  Link2,
  LogOut,
  Mic,
  QrCode,
  RefreshCw,
  Send,
  XCircle,
  Zap,
} from "lucide-react";
import {
  auth,
  clearLocalFirebaseConfig,
  db,
  DEFAULT_AUTH_DOMAIN,
  DEFAULT_DATABASE_ID,
  DEFAULT_PROJECT_ID,
  googleProvider,
  isFirebaseConfigured,
  isUsingLocalFirebaseConfig,
  saveLocalFirebaseConfig,
} from "./firebase.js";
import {
  getOrCreateWebIdentity,
  rotateWebDeviceId,
  updateWebDeviceName,
} from "./utils/deviceIdentity.js";

function parseSyncCode(raw) {
  const trimmed = (raw || "").trim();
  const prefix = "pairsync://join/";
  const extracted = trimmed.toLowerCase().startsWith(prefix)
    ? trimmed.slice(prefix.length).split("?")[0]
    : trimmed;
  return extracted.replace(/[^a-zA-Z0-9_-]/g, "").slice(0, 12);
}

export default function App() {
  const [user, setUser] = useState(null);
  const [authReady, setAuthReady] = useState(false);
  const [identity, setIdentity] = useState(() => getOrCreateWebIdentity());
  const [sessions, setSessions] = useState([]);
  const [selectedSessionId, setSelectedSessionId] = useState(null);
  const [requests, setRequests] = useState([]);
  const [joinCode, setJoinCode] = useState("");
  const [requestType, setRequestType] = useState("PERMISSION");
  const [requestTitle, setRequestTitle] = useState("Approve Web Session");
  const [requestPayload, setRequestPayload] = useState(
    "Allow browser companion to sync workspace permissions"
  );
  const [statusMessage, setStatusMessage] = useState("");
  const [busy, setBusy] = useState(false);
  const [webApiKey, setWebApiKey] = useState("");
  const [webAppId, setWebAppId] = useState("");
  const [configError, setConfigError] = useState("");
  const [authError, setAuthError] = useState("");
  const [cameraLens, setCameraLens] = useState("back");

  useEffect(() => {
    if (!isFirebaseConfigured || !auth) {
      setAuthReady(true);
      return;
    }
    getRedirectResult(auth).catch((err) => {
      if (err?.code === "auth/unauthorized-domain") {
        setAuthError(
          `Domain "${window.location.hostname}" is not authorized. Add it in Firebase Console → Authentication → Settings → Authorized domains.`
        );
      } else if (err?.message) {
        setAuthError(err.message);
      }
    });
    const unsub = onAuthStateChanged(auth, (firebaseUser) => {
      setUser(firebaseUser);
      setAuthReady(true);
    });
    return () => unsub();
  }, []);

  useEffect(() => {
    if (!user || !db) {
      setSessions([]);
      setSelectedSessionId(null);
      setRequests([]);
      return;
    }

    const q = query(
      collection(db, "pairing_sessions"),
      where("memberUids", "array-contains", user.uid)
    );
    const unsub = onSnapshot(
      q,
      (snap) => {
        const next = snap.docs
          .map((d) => ({ id: d.id, ...d.data() }))
          .sort(
            (a, b) =>
              (b.updatedAt?.seconds || b.createdAt?.seconds || 0) -
              (a.updatedAt?.seconds || a.createdAt?.seconds || 0)
          );
        setSessions(next);
        setSelectedSessionId((prev) => {
          if (prev && next.some((s) => s.id === prev)) return prev;
          return next.find((s) => s.status !== "closed")?.id || next[0]?.id || null;
        });
      },
      (err) => {
        setStatusMessage(err.message || "Failed to observe pairing sessions.");
      }
    );
    return () => unsub();
  }, [user]);

  const activeSession = useMemo(
    () => sessions.find((s) => s.id === selectedSessionId) || null,
    [sessions, selectedSessionId]
  );

  useEffect(() => {
    if (!user || !db || !activeSession?.id) {
      setRequests([]);
      return;
    }
    const q = query(
      collection(db, "pairing_sessions", activeSession.id, "sync_requests"),
      where("memberUids", "array-contains", user.uid)
    );
    const unsub = onSnapshot(
      q,
      (snap) => {
        const next = snap.docs
          .map((d) => ({ id: d.id, ...d.data() }))
          .sort((a, b) => (b.createdAt?.seconds || 0) - (a.createdAt?.seconds || 0));
        setRequests(next);
      },
      (err) => {
        setStatusMessage(err.message || "Failed to stream live sync requests.");
      }
    );
    return () => unsub();
  }, [user, activeSession?.id]);

  async function handleHostSession() {
    if (!user) return;
    setBusy(true);
    setStatusMessage("");
    try {
      let code = "";
      for (let i = 0; i < 6; i++) {
        const candidate = String(Math.floor(100000 + Math.random() * 900000));
        const existing = await getDoc(doc(db, "pairing_sessions", candidate));
        if (!existing.exists()) {
          code = candidate;
          break;
        }
      }
      if (!code) throw new Error("Could not allocate a unique sync code.");

      const expiresAt = Timestamp.fromDate(new Date(Date.now() + 15 * 60 * 1000));
      await setDoc(doc(db, "pairing_sessions", code), {
        syncCode: code,
        hostUid: user.uid,
        hostDeviceId: identity.deviceId,
        hostDeviceName: identity.deviceName,
        memberUids: [user.uid],
        status: "waiting",
        expiresAt,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      setSelectedSessionId(code);
      setStatusMessage(`Session ${code} created. Scan QR or enter code on Android.`);
    } catch (err) {
      setStatusMessage(err.message || "Failed to create session.");
    } finally {
      setBusy(false);
    }
  }

  async function handleJoinSession(e) {
    e.preventDefault();
    if (!user) return;
    const code = parseSyncCode(joinCode);
    if (code.length < 4) {
      setStatusMessage("Enter a valid 4–12 character sync code.");
      return;
    }
    setBusy(true);
    setStatusMessage("");
    try {
      const ref = doc(db, "pairing_sessions", code);
      const snap = await getDoc(ref);
      if (!snap.exists()) {
        throw new Error(`No active session found for code ${code}.`);
      }
      const data = snap.data();
      if (data.status === "closed") {
        throw new Error("This session has already been closed.");
      }
      if (
        data.status === "waiting" &&
        typeof data.expiresAt?.toMillis === "function" &&
        data.expiresAt.toMillis() <= Date.now()
      ) {
        throw new Error("This pairing session has expired.");
      }
      if (data.status === "paired") {
        if (data.memberUids?.includes(user.uid)) {
          setSelectedSessionId(code);
          setJoinCode("");
          setStatusMessage(`Connected to paired session ${code}.`);
          return;
        }
        throw new Error("Session is already paired with another account.");
      }

      const updatePayload = {
        peerDeviceId: identity.deviceId,
        peerDeviceName: identity.deviceName,
        status: "paired",
        updatedAt: serverTimestamp(),
      };
      if (!data.memberUids?.includes(user.uid)) {
        updatePayload.memberUids = [...(data.memberUids || []), user.uid];
      }
      await updateDoc(ref, updatePayload);
      setSelectedSessionId(code);
      setJoinCode("");
      setStatusMessage(`Paired with ${data.hostDeviceName} on session ${code}!`);
    } catch (err) {
      setStatusMessage(err.message || "Failed to join session.");
    } finally {
      setBusy(false);
    }
  }

  async function dispatchSyncRequest({ type, title, payload }) {
    if (!user || !activeSession) return;
    setBusy(true);
    try {
      const sessionSnap = await getDoc(doc(db, "pairing_sessions", activeSession.id));
      const live = sessionSnap.data();
      if (!live || live.status === "closed") {
        throw new Error("Session is closed.");
      }
      await addDoc(collection(db, "pairing_sessions", activeSession.id, "sync_requests"), {
        sessionId: activeSession.id,
        senderUid: user.uid,
        senderDeviceId: identity.deviceId,
        senderDeviceName: identity.deviceName,
        memberUids: live.memberUids,
        requestType: type,
        title,
        payload,
        status: "pending",
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      setStatusMessage(`Dispatched "${title}" to session ${activeSession.syncCode}.`);
    } catch (err) {
      setStatusMessage(err.message || "Failed to send request.");
    } finally {
      setBusy(false);
    }
  }

  async function handleSendRequest(e) {
    e.preventDefault();
    const title = requestTitle.trim().slice(0, 100);
    const payload = requestPayload.trim().slice(0, 1000);
    if (!title) return;
    await dispatchSyncRequest({ type: requestType, title, payload });
  }

  async function handleRemoteHardwareTrigger(kind) {
    if (kind === "camera") {
      const lens = cameraLens === "front" ? "front" : "back";
      await dispatchSyncRequest({
        type: "ACTION_TRIGGER",
        title: `Open Remote ${lens === "front" ? "Front" : "Back"} Camera`,
        payload: `ACTION:OPEN_CAMERA|lens=${lens}`,
      });
    } else {
      await dispatchSyncRequest({
        type: "ACTION_TRIGGER",
        title: "Open Remote Microphone",
        payload: "ACTION:OPEN_MIC|mode=monitor",
      });
    }
  }

  async function handleRespond(req, accept) {
    if (!user || !activeSession) return;
    setBusy(true);
    try {
      await updateDoc(
        doc(db, "pairing_sessions", activeSession.id, "sync_requests", req.id),
        {
          status: accept ? "accepted" : "rejected",
          respondedByDeviceId: identity.deviceId,
          responseNote: accept ? "Approved from browser" : "Declined from browser",
          updatedAt: serverTimestamp(),
        }
      );
      setStatusMessage(
        accept ? `Accepted "${req.title}"` : `Declined "${req.title}"`
      );
    } catch (err) {
      setStatusMessage(err.message || "Failed to update request.");
    } finally {
      setBusy(false);
    }
  }

  async function handleCloseSession() {
    if (!user || !db || !activeSession || activeSession.status === "closed") return;
    setBusy(true);
    try {
      await updateDoc(doc(db, "pairing_sessions", activeSession.id), {
        status: "closed",
        updatedAt: serverTimestamp(),
      });
      setStatusMessage(`Closed session ${activeSession.syncCode}.`);
    } catch (err) {
      setStatusMessage(err.message || "Failed to close session.");
    } finally {
      setBusy(false);
    }
  }

  function handleSaveBrowserConfig(e) {
    e.preventDefault();
    if (!webApiKey.trim() || !webAppId.trim()) {
      setConfigError("Please enter both your Firebase Web API Key and Web App ID.");
      return;
    }
    saveLocalFirebaseConfig({
      apiKey: webApiKey,
      appId: webAppId,
      authDomain: DEFAULT_AUTH_DOMAIN,
      projectId: DEFAULT_PROJECT_ID,
      databaseId: DEFAULT_DATABASE_ID,
    });
    window.location.reload();
  }

  if (!isFirebaseConfigured) {
    return (
      <div className="shell">
        <div className="card stack" style={{ maxWidth: 640, margin: "32px auto" }}>
          <div className="brand">
            <div className="brand-badge">
              <Zap size={22} />
            </div>
            <div>
              <h2 style={{ margin: 0 }}>Firebase Web Config Required</h2>
              <div className="muted">Connect {window.location.host} to PairSync Firebase</div>
            </div>
          </div>

          <div className="subcard stack">
            <strong>Option 1: Quick Connect in this browser</strong>
            <p className="muted" style={{ margin: 0 }}>
              Open Firebase Console → Project Settings → Your apps → Web App, then paste your{" "}
              <code>apiKey</code> and <code>appId</code> below. Also add{" "}
              <code>{window.location.hostname}</code> under Authentication → Settings → Authorized
              domains.
            </p>
            <form className="stack" onSubmit={handleSaveBrowserConfig}>
              <label>
                <span className="muted">VITE_FIREBASE_API_KEY</span>
                <input
                  value={webApiKey}
                  onChange={(e) => setWebApiKey(e.target.value)}
                  placeholder="AIzaSy..."
                />
              </label>
              <label>
                <span className="muted">VITE_FIREBASE_APP_ID</span>
                <input
                  value={webAppId}
                  onChange={(e) => setWebAppId(e.target.value)}
                  placeholder="1:607256581382:web:..."
                />
              </label>
              {configError && <div className="muted" style={{ color: "#fb7185" }}>{configError}</div>}
              <button className="btn-primary" type="submit">
                Save &amp; Connect
              </button>
            </form>
          </div>

          <div className="subcard stack">
            <strong>Option 2: Set Environment Variables in Vercel (or web/.env.local)</strong>
            <pre
              className="mono"
              style={{
                margin: 0,
                fontSize: "0.78rem",
                whiteSpace: "pre-wrap",
                color: "#94a3b8",
              }}
            >
{`VITE_FIREBASE_API_KEY=<your-web-api-key>
VITE_FIREBASE_APP_ID=<your-web-app-id>
VITE_FIREBASE_AUTH_DOMAIN=${DEFAULT_AUTH_DOMAIN}
VITE_FIREBASE_PROJECT_ID=${DEFAULT_PROJECT_ID}
VITE_FIRESTORE_DATABASE_ID=${DEFAULT_DATABASE_ID}`}
            </pre>
          </div>
        </div>
      </div>
    );
  }

  if (!authReady) {
    return (
      <div className="shell">
        <p className="muted">Initializing PairSync Web Companion...</p>
      </div>
    );
  }

  async function handleWebGoogleSignIn(forceRedirect = false) {
    if (!auth || !googleProvider) return;
    setAuthError("");
    setBusy(true);
    try {
      if (forceRedirect) {
        await signInWithRedirect(auth, googleProvider);
        return;
      }
      await signInWithPopup(auth, googleProvider);
    } catch (err) {
      const code = err?.code || "";
      if (
        code === "auth/popup-blocked" ||
        code === "auth/operation-not-supported-in-this-environment"
      ) {
        try {
          await signInWithRedirect(auth, googleProvider);
          return;
        } catch (redirectErr) {
          setAuthError(redirectErr?.message || "Google Redirect Sign-In failed.");
        }
      } else if (code === "auth/unauthorized-domain") {
        setAuthError(
          `Domain "${window.location.hostname}" is not authorized in Firebase. Add "${window.location.hostname}" under Firebase Console → Authentication → Settings → Authorized domains.`
        );
      } else if (code === "auth/invalid-api-key") {
        setAuthError(
          "Invalid Firebase Web API key. Check VITE_FIREBASE_API_KEY or reset your browser config below."
        );
      } else if (code !== "auth/popup-closed-by-user") {
        setAuthError(err?.message || "Google Sign-In failed.");
      } else {
        setAuthError(
          "Sign-in popup was closed before completing. Try \"Redirect Sign-In\" below if using a mobile browser."
        );
      }
    } finally {
      setBusy(false);
    }
  }

  if (!user) {
    return (
      <div className="shell">
        <div className="card stack" style={{ maxWidth: 480, margin: "64px auto" }}>
          <div className="brand">
            <div className="brand-badge">
              <Zap size={22} />
            </div>
            <div>
              <h2 style={{ margin: 0 }}>PairSync Web Companion</h2>
              <div className="muted">Accept mobile pairing requests in real time</div>
            </div>
          </div>
          <p className="muted" style={{ margin: 0 }}>
            Sign in with Google to connect to the same Firestore sync bridge as your Android
            app while keeping an anonymous browser Device UUID.
          </p>

          {authError && (
            <div
              className="subcard"
              style={{
                borderColor: "rgba(251, 113, 133, 0.6)",
                color: "#fda4af",
                fontSize: "0.88rem",
              }}
            >
              {authError}
            </div>
          )}

          <button
            className="btn-primary"
            style={{ width: "100%" }}
            disabled={busy}
            onClick={() => handleWebGoogleSignIn(false)}
          >
            {busy ? "Signing in..." : "Sign in with Google"}
          </button>

          <button
            className="btn-ghost"
            style={{ width: "100%" }}
            disabled={busy}
            onClick={() => handleWebGoogleSignIn(true)}
          >
            Use Redirect Sign-In (Mobile / Popup Blocked)
          </button>

          {isUsingLocalFirebaseConfig && (
            <button
              className="btn-danger-outline"
              style={{ width: "100%" }}
              onClick={() => {
                clearLocalFirebaseConfig();
                window.location.reload();
              }}
            >
              Reset Saved Firebase Web Config
            </button>
          )}
        </div>
      </div>
    );
  }

  return (
    <div className="shell">
      <header className="topbar">
        <div className="brand">
          <div className="brand-badge">
            <Zap size={22} />
          </div>
          <div>
            <h1 style={{ margin: 0, fontSize: "1.4rem" }}>PairSync Web Companion</h1>
            <div className="muted mono">
              UUID: {identity.deviceId.slice(0, 8).toUpperCase()} · {identity.deviceName}
            </div>
          </div>
        </div>
        <div className="row" style={{ flexWrap: "wrap" }}>
          <span className="muted">{user.email}</span>
          {isUsingLocalFirebaseConfig && (
            <button
              className="btn-ghost"
              onClick={() => {
                clearLocalFirebaseConfig();
                window.location.reload();
              }}
            >
              Reset Config
            </button>
          )}
          <button className="btn-ghost" onClick={() => signOut(auth)}>
            <LogOut size={16} /> Sign Out
          </button>
        </div>
      </header>

      {statusMessage && <div className="banner">{statusMessage}</div>}

      <div className="grid">
        {/* Left Column: Pairing Controls & Browser Identity */}
        <div className="stack">
          <section className="card stack">
            <div className="between">
              <h2 style={{ margin: 0, fontSize: "1.1rem" }} className="row">
                <QrCode size={18} color="#22d3ee" /> Host or Join Session
              </h2>
              <button className="btn-primary" disabled={busy} onClick={handleHostSession}>
                Generate Code &amp; QR
              </button>
            </div>

            {sessions.filter((s) => s.status !== "closed").length > 1 && (
              <div className="row" style={{ flexWrap: "wrap" }}>
                {sessions
                  .filter((s) => s.status !== "closed")
                  .map((s) => (
                    <button
                      key={s.id}
                      type="button"
                      className={s.id === activeSession?.id ? "btn-primary" : "btn-ghost"}
                      style={{ padding: "6px 12px", fontSize: "0.82rem" }}
                      onClick={() => setSelectedSessionId(s.id)}
                    >
                      #{s.syncCode}
                    </button>
                  ))}
              </div>
            )}

            {activeSession && activeSession.status !== "closed" && (
              <div className="subcard stack" style={{ alignItems: "center", textAlign: "center" }}>
                <div className="between" style={{ width: "100%" }}>
                  <span
                    className={`pill ${
                      activeSession.status === "paired" ? "pill-paired" : "pill-waiting"
                    }`}
                  >
                    {activeSession.status === "paired"
                      ? `PAIRED · ${activeSession.peerDeviceName || activeSession.hostDeviceName}`
                      : "WAITING FOR DEVICE"}
                  </span>
                  <button
                    type="button"
                    className="btn-danger-outline"
                    style={{ padding: "6px 10px", fontSize: "0.78rem" }}
                    disabled={busy}
                    onClick={handleCloseSession}
                  >
                    Close
                  </button>
                </div>
                <div className="qr-wrap">
                  <QRCodeSVG
                    value={`pairsync://join/${activeSession.syncCode}?host=${activeSession.hostDeviceId.slice(
                      0,
                      8
                    )}`}
                    size={164}
                  />
                </div>
                <div className="mono" style={{ fontSize: "1.6rem", color: "#22d3ee" }}>
                  {activeSession.syncCode}
                </div>
              </div>
            )}

            <form className="stack" onSubmit={handleJoinSession}>
              <label>
                <span className="muted">Enter 6-Digit Sync Code from Android</span>
                <input
                  value={joinCode}
                  onChange={(e) => setJoinCode(e.target.value)}
                  placeholder="e.g. 789241"
                  maxLength={12}
                />
              </label>
              <button className="btn-mint" type="submit" disabled={busy || joinCode.trim().length < 4}>
                <Link2 size={16} /> Pair Browser Session
              </button>
            </form>
          </section>

          <section className="card stack">
            <h2 style={{ margin: 0, fontSize: "1.1rem" }} className="row">
              <Fingerprint size={18} color="#34d399" /> Browser Anonymous Identity
            </h2>
            <div className="subcard mono" style={{ fontSize: "0.82rem", wordBreak: "break-all" }}>
              {identity.deviceId}
            </div>
            <div className="row">
              <input
                value={identity.deviceName}
                onChange={(e) => {
                  const name = updateWebDeviceName(e.target.value);
                  setIdentity((prev) => ({ ...prev, deviceName: name }));
                }}
                placeholder="Browser alias"
              />
              <button
                className="btn-ghost"
                type="button"
                onClick={() => {
                  const nextId = rotateWebDeviceId();
                  setIdentity((prev) => ({ ...prev, deviceId: nextId }));
                  setStatusMessage(`Rotated browser UUID to ${nextId.slice(0, 8).toUpperCase()}`);
                }}
              >
                <RefreshCw size={16} /> Rotate
              </button>
            </div>
          </section>
        </div>

        {/* Right Column: Remote Hardware, Composer & Approval Stream */}
        <div className="stack">
          <section className="card stack">
            <div className="between">
              <h2 style={{ margin: 0, fontSize: "1.1rem" }} className="row">
                <Camera size={18} color="#34d399" /> Remote Mobile Hardware
              </h2>
              <select
                value={cameraLens}
                onChange={(e) => setCameraLens(e.target.value)}
                style={{ width: "auto", marginTop: 0, padding: "6px 10px", fontSize: "0.82rem" }}
              >
                <option value="back">Back Camera</option>
                <option value="front">Front Camera</option>
              </select>
            </div>
            <p className="muted" style={{ margin: 0 }}>
              Send a consent-gated hardware trigger to your paired Android device to open its live
              camera viewfinder or microphone monitor.
            </p>
            <div className="row" style={{ flexWrap: "wrap" }}>
              <button
                type="button"
                className="btn-primary"
                style={{ flex: 1, minWidth: 160 }}
                disabled={busy || !activeSession || activeSession.status === "closed"}
                onClick={() => handleRemoteHardwareTrigger("camera")}
              >
                <Camera size={16} /> Open Mobile Camera
              </button>
              <button
                type="button"
                className="btn-mint"
                style={{ flex: 1, minWidth: 160 }}
                disabled={busy || !activeSession || activeSession.status === "closed"}
                onClick={() => handleRemoteHardwareTrigger("mic")}
              >
                <Mic size={16} /> Open Mobile Mic
              </button>
            </div>
          </section>

          <section className="card stack">
            <h2 style={{ margin: 0, fontSize: "1.1rem" }} className="row">
              <Send size={18} color="#22d3ee" /> Dispatch Sync Request
            </h2>
            <form className="stack" onSubmit={handleSendRequest}>
              <select value={requestType} onChange={(e) => setRequestType(e.target.value)}>
                <option value="PERMISSION">PERMISSION</option>
                <option value="DATA_SYNC">DATA_SYNC</option>
                <option value="ACTION_TRIGGER">ACTION_TRIGGER</option>
              </select>
              <input
                value={requestTitle}
                onChange={(e) => setRequestTitle(e.target.value)}
                placeholder="Request title"
                maxLength={100}
              />
              <textarea
                rows={2}
                value={requestPayload}
                onChange={(e) => setRequestPayload(e.target.value)}
                placeholder="Permission scope or data payload"
                maxLength={1000}
              />
              <button
                className="btn-primary"
                type="submit"
                disabled={busy || !activeSession || activeSession.status === "closed"}
              >
                <Send size={16} /> Send to Paired Device
              </button>
            </form>
          </section>

          <section className="card stack">
            <div className="between">
              <h2 style={{ margin: 0, fontSize: "1.1rem" }}>Live Request &amp; Approval Stream</h2>
              {activeSession && (
                <span className="muted mono">Session {activeSession.syncCode}</span>
              )}
            </div>

            {requests.length === 0 ? (
              <div className="subcard muted">
                No sync requests yet. Pair with your Android device and send a request to accept or
                decline it instantaneously.
              </div>
            ) : (
              requests.map((req) => (
                <div key={req.id} className="subcard stack">
                  <div className="between">
                    <span className="pill pill-waiting">{req.requestType}</span>
                    <span className="muted mono">
                      {req.senderDeviceId === identity.deviceId
                        ? "This browser"
                        : req.senderDeviceName}
                    </span>
                  </div>
                  <strong>{req.title}</strong>
                  {req.payload && <div className="muted">{req.payload}</div>}

                  {req.status === "pending" ? (
                    <div className="row">
                      <button
                        className="btn-mint"
                        style={{ flex: 1 }}
                        disabled={busy}
                        onClick={() => handleRespond(req, true)}
                      >
                        <CheckCircle2 size={16} /> Accept
                      </button>
                      <button
                        className="btn-danger-outline"
                        style={{ flex: 1 }}
                        disabled={busy}
                        onClick={() => handleRespond(req, false)}
                      >
                        <XCircle size={16} /> Decline
                      </button>
                    </div>
                  ) : (
                    <div className="stack" style={{ gap: 6 }}>
                      <span
                        className={`pill ${
                          req.status === "accepted" ? "pill-paired" : "pill-rejected"
                        }`}
                      >
                        {req.status.toUpperCase()} BY{" "}
                        {req.respondedByDeviceId?.slice(0, 6).toUpperCase() || "PEER"}
                      </span>
                      {req.responseNote && (
                        <div className="muted" style={{ fontSize: "0.84rem" }}>
                          {req.responseNote}
                        </div>
                      )}
                    </div>
                  )}
                </div>
              ))
            )}
          </section>
        </div>
      </div>
    </div>
  );
}
