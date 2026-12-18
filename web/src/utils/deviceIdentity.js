const DEVICE_ID_KEY = "pairsync_web_device_id";
const DEVICE_NAME_KEY = "pairsync_web_device_name";

function generateUuidV4() {
  if (typeof crypto !== "undefined" && typeof crypto.randomUUID === "function") {
    return crypto.randomUUID();
  }
  return "xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx".replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0;
    const v = c === "x" ? r : (r & 0x3) | 0x8;
    return v.toString(16);
  });
}

export function getOrCreateWebIdentity() {
  let deviceId = localStorage.getItem(DEVICE_ID_KEY);
  if (!deviceId) {
    deviceId = generateUuidV4();
    localStorage.setItem(DEVICE_ID_KEY, deviceId);
  }
  let deviceName = localStorage.getItem(DEVICE_NAME_KEY);
  if (!deviceName) {
    deviceName = "Web Companion";
    localStorage.setItem(DEVICE_NAME_KEY, deviceName);
  }
  return { deviceId, deviceName };
}

export function updateWebDeviceName(name) {
  const sanitized = (name || "").trim().slice(0, 60) || "Web Companion";
  localStorage.setItem(DEVICE_NAME_KEY, sanitized);
  return sanitized;
}

export function rotateWebDeviceId() {
  const nextId = generateUuidV4();
  localStorage.setItem(DEVICE_ID_KEY, nextId);
  return nextId;
}
