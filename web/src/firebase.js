import { initializeApp } from "firebase/app";
import { getAuth, GoogleAuthProvider } from "firebase/auth";
import { getFirestore } from "firebase/firestore";

const LOCAL_CONFIG_KEY = "pairsync_web_firebase_config";

export const DEFAULT_PROJECT_ID = "gen-lang-client-0712496286";
export const DEFAULT_AUTH_DOMAIN = "gen-lang-client-0712496286.firebaseapp.com";
export const DEFAULT_DATABASE_ID =
  "ai-studio-android-pairsync-cc7e9efc-2a92-4484-abb8-60c6628a3d4b";

function readLocalFirebaseConfig() {
  try {
    const raw = localStorage.getItem(LOCAL_CONFIG_KEY);
    return raw ? JSON.parse(raw) : {};
  } catch {
    return {};
  }
}

export function saveLocalFirebaseConfig({ apiKey, appId, authDomain, projectId, databaseId }) {
  localStorage.setItem(
    LOCAL_CONFIG_KEY,
    JSON.stringify({
      apiKey: (apiKey || "").trim(),
      appId: (appId || "").trim(),
      authDomain: (authDomain || DEFAULT_AUTH_DOMAIN).trim(),
      projectId: (projectId || DEFAULT_PROJECT_ID).trim(),
      databaseId: (databaseId || DEFAULT_DATABASE_ID).trim(),
    })
  );
}

export function clearLocalFirebaseConfig() {
  localStorage.removeItem(LOCAL_CONFIG_KEY);
}

const localCfg = readLocalFirebaseConfig();
const envApiKey = import.meta.env.VITE_FIREBASE_API_KEY;
const envAppId = import.meta.env.VITE_FIREBASE_APP_ID;

export const isUsingLocalFirebaseConfig = Boolean(
  (!envApiKey || !envAppId) && localCfg.apiKey && localCfg.appId
);

const firebaseConfig = {
  apiKey: envApiKey || localCfg.apiKey || "",
  authDomain: import.meta.env.VITE_FIREBASE_AUTH_DOMAIN || localCfg.authDomain || DEFAULT_AUTH_DOMAIN,
  projectId: import.meta.env.VITE_FIREBASE_PROJECT_ID || localCfg.projectId || DEFAULT_PROJECT_ID,
  appId: envAppId || localCfg.appId || "",
};

export const isFirebaseConfigured = Boolean(
  firebaseConfig.apiKey && firebaseConfig.projectId && firebaseConfig.appId
);

const app = isFirebaseConfigured ? initializeApp(firebaseConfig) : null;
const databaseId =
  import.meta.env.VITE_FIRESTORE_DATABASE_ID || localCfg.databaseId || DEFAULT_DATABASE_ID;

export const auth = app ? getAuth(app) : null;
export const googleProvider = app ? new GoogleAuthProvider() : null;
export const db = app ? getFirestore(app, databaseId) : null;
