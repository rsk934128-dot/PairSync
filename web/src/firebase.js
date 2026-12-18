import { initializeApp } from "firebase/app";
import { getAuth, GoogleAuthProvider } from "firebase/auth";
import { getFirestore } from "firebase/firestore";

const LOCAL_CONFIG_KEY = "pairsync_web_firebase_config";

export const DEFAULT_PROJECT_ID = "gen-lang-client-0712496286";
export const DEFAULT_AUTH_DOMAIN = "gen-lang-client-0712496286.firebaseapp.com";
export const DEFAULT_DATABASE_ID =
  "ai-studio-android-pairsync-cc7e9efc-2a92-4484-abb8-60c6628a3d4b";

const DEFAULT_WEB_CONFIG = {
  apiKey: "AIzaSyAnmytE05URnd9or33aSaGHe4Jz8zUINkA",
  authDomain: DEFAULT_AUTH_DOMAIN,
  projectId: DEFAULT_PROJECT_ID,
  storageBucket: "gen-lang-client-0712496286.firebasestorage.app",
  messagingSenderId: "607256581382",
  appId: "1:607256581382:web:7dd1cf5103a709e0f47a87",
};

export function saveLocalFirebaseConfig() {
  // Web app config is now built into DEFAULT_WEB_CONFIG; clear any stale override.
  clearLocalFirebaseConfig();
}

export function clearLocalFirebaseConfig() {
  try {
    localStorage.removeItem(LOCAL_CONFIG_KEY);
  } catch {
    // ignore storage errors
  }
}

// Clear any stale browser-cached key from earlier setup attempts so the new Web App key takes effect immediately.
clearLocalFirebaseConfig();

export const isUsingLocalFirebaseConfig = false;

const firebaseConfig = {
  apiKey: import.meta.env.VITE_FIREBASE_API_KEY || DEFAULT_WEB_CONFIG.apiKey,
  authDomain: import.meta.env.VITE_FIREBASE_AUTH_DOMAIN || DEFAULT_WEB_CONFIG.authDomain,
  projectId: import.meta.env.VITE_FIREBASE_PROJECT_ID || DEFAULT_WEB_CONFIG.projectId,
  storageBucket:
    import.meta.env.VITE_FIREBASE_STORAGE_BUCKET || DEFAULT_WEB_CONFIG.storageBucket,
  messagingSenderId:
    import.meta.env.VITE_FIREBASE_MESSAGING_SENDER_ID || DEFAULT_WEB_CONFIG.messagingSenderId,
  appId: import.meta.env.VITE_FIREBASE_APP_ID || DEFAULT_WEB_CONFIG.appId,
};

export const isFirebaseConfigured = Boolean(
  firebaseConfig.apiKey && firebaseConfig.projectId && firebaseConfig.appId
);

const app = isFirebaseConfigured ? initializeApp(firebaseConfig) : null;
const databaseId = import.meta.env.VITE_FIRESTORE_DATABASE_ID || DEFAULT_DATABASE_ID;

export const auth = app ? getAuth(app) : null;
export const googleProvider = app ? new GoogleAuthProvider() : null;
export const db = app ? getFirestore(app, databaseId) : null;
