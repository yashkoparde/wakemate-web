import {
  FaceLandmarker,
  FilesetResolver,
} from "https://cdn.jsdelivr.net/npm/@mediapipe/tasks-vision@0.10.14/vision_bundle.mjs";

// --- Detection Thresholds (from spec) ---
const EAR_THRESHOLD = 0.20;
const EAR_PROLONGED_MS = 1500; // 1.5s

const MAR_THRESHOLD = 0.25;
const MAR_DURATION_MS = 800;   // 0.8s

const YAW_MAX_DEG = 20;
const PITCH_MAX_DEG = 15;
const ROLL_MAX_DEG = 15;

const MAX_WARNINGS = 3;
const WARNING_COOLDOWN_MS = 3500;
const NO_FACE_CAMERA_OFF_MS = 2000;
const EYES_CLOSED_ALARM_MS = 5000;

// --- DOM Elements ---
const loadingScreen = document.getElementById("loading-screen");
const loadingStatus = document.getElementById("loading-status");
const loadingBarFill = document.getElementById("loading-bar-fill");
const appEl = document.getElementById("app");

const video = document.getElementById("webcam");
const canvas = document.getElementById("overlay");
const ctx = canvas.getContext("2d");

const statusDot = document.getElementById("status-dot");
const stateBadge = document.getElementById("state-badge");
const alertBanner = document.getElementById("alert-banner");
const alertText = document.getElementById("alert-text");

const earValEl = document.getElementById("ear-val");
const marValEl = document.getElementById("mar-val");
const yawValEl = document.getElementById("yaw-val");
const pitchValEl = document.getElementById("pitch-val");
const rollValEl = document.getElementById("roll-val");
const obdSpeedValEl = document.getElementById("obd-speed-val");
const obdRpmValEl = document.getElementById("obd-rpm-val");
const warningCountEl = document.getElementById("warning-count");
const ackBtn = document.getElementById("ack-btn");
const connectArduinoBtn = document.getElementById("connect-arduino-btn");
const serialStatusEl = document.getElementById("serial-status");
const eventLogEl = document.getElementById("event-log");
const sosBtn = document.getElementById("sos-btn");
const gpsStatusEl = document.getElementById("gps-status");
const navParkingLink = document.getElementById("nav-parking-link");
const relocateBtn = document.getElementById("relocate-btn");
const tierNearBtn = document.getElementById("tier-near-btn");
const tierMedBtn = document.getElementById("tier-med-btn");
const tierFarBtn = document.getElementById("tier-far-btn");
const statsSummaryEl = document.getElementById("stats-summary");
const pdfReportBtn = document.getElementById("pdf-report-btn");

// --- State ---
let faceLandmarker = null;
let currentState = "NORMAL"; // NORMAL | CAMERA_OFF | WARNING | ALARM
let warningCount = 0;
let lastWarningSentAt = 0;

let earBelowStart = null;
let marAboveStart = null;
let poseExceedStart = null;
let noFaceStart = null;

// Web Serial
let serialPort = null;
let serialWriter = null;

function logEvent(msg) {
  const li = document.createElement("li");
  const time = new Date().toLocaleTimeString();
  li.textContent = `[${time}] ${msg}`;
  eventLogEl.prepend(li);
  if (eventLogEl.children.length > 40) {
    eventLogEl.removeChild(eventLogEl.lastChild);
  }
}

let alarmOsc = null;
let alarmInterval = null;

function startAlarmSound() {
  if (alarmInterval) return;
  const AudioCtx = window.AudioContext || window.webkitAudioContext;
  if (!AudioCtx) return;
  const ctxAudio = new AudioCtx();
  let high = true;
  alarmInterval = setInterval(() => {
    const osc = ctxAudio.createOscillator();
    const gain = ctxAudio.createGain();
    osc.type = "sawtooth";
    osc.frequency.value = high ? 880 : 660;
    high = !high;
    gain.gain.setValueAtTime(0.18, ctxAudio.currentTime);
    gain.gain.exponentialRampToValueAtTime(0.001, ctxAudio.currentTime + 0.28);
    osc.connect(gain);
    gain.connect(ctxAudio.destination);
    osc.start();
    osc.stop(ctxAudio.currentTime + 0.28);
  }, 320);
}

function stopAlarmSound() {
  if (alarmInterval) {
    clearInterval(alarmInterval);
    alarmInterval = null;
  }
}

function speakAlert(text) {
  if (!("speechSynthesis" in window)) return;
  window.speechSynthesis.cancel();
  const utter = new SpeechSynthesisUtterance(text);
  utter.rate = 1.05;
  utter.pitch = 1.0;
  window.speechSynthesis.speak(utter);
}

async function sendArduinoState(newState) {
  if (newState === currentState) return;
  currentState = newState;

  // Update UI badges
  statusDot.className = `status-dot ${newState.toLowerCase()}`;
  stateBadge.className = `state-badge ${newState.toLowerCase()}`;
  stateBadge.textContent = newState;

  if (newState === "NORMAL") {
    alertBanner.classList.add("hidden");
    stopAlarmSound();
  } else {
    alertBanner.classList.remove("hidden");
    if (newState === "CAMERA_OFF") {
      alertText.textContent = "CAMERA_OFF: Eyes covered or face not visible (Red LED ON)";
      speakAlert("Camera blocked or eyes covered. Please keep your face visible.");
    } else if (newState === "WARNING") {
      alertText.textContent = `WARNING (${warningCount}/${MAX_WARNINGS}): Drowsiness / Head tilt detected`;
      speakAlert(`Warning ${warningCount} of ${MAX_WARNINGS}. Drowsiness detected. Please stay alert.`);
    } else if (newState === "ALARM") {
      alertText.textContent = "ALARM: 3 warnings reached — Click Acknowledge or press Reset";
      startAlarmSound();
      speakAlert("Critical alarm! Three warnings reached. Please pull over to the nearest safe spot.");
      if (map && currentCoords && nearestSpot) {
        map.fitBounds([
          [currentCoords.lat, currentCoords.lng],
          [nearestSpot.lat, nearestSpot.lng],
        ], { padding: [30, 30] });
      }
    }
  }
  if (statsSummaryEl) {
    statsSummaryEl.textContent = `Warnings: ${warningCount} · State: ${newState}`;
  }

  logEvent(`TX -> ${newState}`);

  if (serialWriter) {
    try {
      const data = new TextEncoder().encode(`${newState}\n`);
      await serialWriter.write(data);
    } catch (err) {
      logEvent(`Serial write error: ${err.message}`);
    }
  }
}

function triggerWarning(reason) {
  const now = performance.now();
  if (currentState === "ALARM") return;
  if (now - lastWarningSentAt < WARNING_COOLDOWN_MS) return;

  lastWarningSentAt = now;
  warningCount = Math.min(MAX_WARNINGS, warningCount + 1);
  warningCountEl.textContent = `${warningCount} / ${MAX_WARNINGS}`;
  logEvent(`Warning #${warningCount}: ${reason}`);

  if (warningCount >= MAX_WARNINGS) {
    ackBtn.disabled = false;
    sendArduinoState("ALARM");
  } else {
    sendArduinoState("WARNING");
  }
}

function resetSystem(source = "WebApp") {
  warningCount = 0;
  warningCountEl.textContent = `0 / ${MAX_WARNINGS}`;
  ackBtn.disabled = true;
  earBelowStart = null;
  marAboveStart = null;
  poseExceedStart = null;
  logEvent(`Reset by ${source}`);
  sendArduinoState("NORMAL");
}

ackBtn.addEventListener("click", () => resetSystem("Acknowledge Button"));
if (pdfReportBtn) {
  pdfReportBtn.addEventListener("click", () => window.print());
}

// --- Web Serial Connection ---
connectArduinoBtn.addEventListener("click", async () => {
  if (!("serial" in navigator)) {
    alert("Web Serial API is not supported in this browser. Use Chrome or Edge.");
    return;
  }

  try {
    serialPort = await navigator.serial.requestPort();
    await serialPort.open({ baudRate: 9600 });
    serialWriter = serialPort.writable.getWriter();
    serialStatusEl.textContent = "Serial: Connected (9600)";
    connectArduinoBtn.textContent = "Arduino Connected";
    connectArduinoBtn.disabled = true;
    logEvent("Arduino connected at 9600 baud");

    readSerialLoop();
  } catch (err) {
    logEvent(`Serial connect failed: ${err.message}`);
  }
});

async function readSerialLoop() {
  const decoder = new TextDecoderStream();
  serialPort.readable.pipeTo(decoder.writable);
  const reader = decoder.readable.getReader();
  let buffer = "";

  try {
    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      buffer += value;
      const lines = buffer.split("\n");
      buffer = lines.pop() ?? "";
      for (const line of lines) {
        const msg = line.trim();
        if (!msg) continue;
        if (msg.startsWith("OBD,")) {
          const parts = msg.split(",");
          if (parts.length === 4) {
            const [, scenario, speed, rpm] = parts;
            if (obdSpeedValEl) obdSpeedValEl.textContent = `${speed} km/h`;
            if (obdRpmValEl) obdRpmValEl.textContent = `${rpm} RPM (${scenario}/3)`;
          }
          continue;
        }
        logEvent(`RX <- ${msg}`);
        if (msg === "RESET") {
          resetSystem("Arduino Hardware Button");
        }
      }
    }
  } catch (err) {
    logEvent(`Serial read error: ${err.message}`);
  }
}

// --- Geometry Helpers ---
function dist(a, b) {
  return Math.hypot(a.x - b.x, a.y - b.y);
}

// EAR = (d1 + d2) / (2 * d3)
function computeEyeEAR(lm, idx) {
  const d1 = dist(lm[idx[1]], lm[idx[5]]);
  const d2 = dist(lm[idx[2]], lm[idx[4]]);
  const d3 = dist(lm[idx[0]], lm[idx[3]]);
  return d3 > 0 ? (d1 + d2) / (2 * d3) : 0;
}

// MAR = (V1 + V2 + V3) / (3 * h)
function computeMAR(lm) {
  const v1 = dist(lm[13], lm[14]);   // center vertical
  const v2 = dist(lm[82], lm[87]);   // left-inner vertical
  const v3 = dist(lm[312], lm[317]); // right-inner vertical
  const h = dist(lm[78], lm[308]);   // horizontal mouth width
  return h > 0 ? (v1 + v2 + v3) / (3 * h) : 0;
}

function extractHeadPoseDeg(matrixData) {
  // 4x4 column-major or row-major rotation matrix from MediaPipe
  const m = matrixData;
  const r00 = m[0], r01 = m[1], r02 = m[2];
  const r10 = m[4], r11 = m[5], r12 = m[6];
  const r20 = m[8], r21 = m[9], r22 = m[10];

  const sy = Math.sqrt(r00 * r00 + r10 * r10);
  let pitch, yaw, roll;
  if (sy > 1e-6) {
    pitch = Math.atan2(r21, r22);
    yaw = Math.atan2(-r20, sy);
    roll = Math.atan2(r10, r00);
  } else {
    pitch = Math.atan2(-r12, r11);
    yaw = Math.atan2(-r20, sy);
    roll = 0;
  }
  const radToDeg = 180 / Math.PI;
  return {
    yaw: yaw * radToDeg,
    pitch: pitch * radToDeg,
    roll: roll * radToDeg,
  };
}

// --- Initialization & Screening Loop ---
async function init() {
  try {
    loadingStatus.textContent = "Loading MediaPipe Face Landmarker...";
    loadingBarFill.style.width = "40%";

    const vision = await FilesetResolver.forVisionTasks(
      "https://cdn.jsdelivr.net/npm/@mediapipe/tasks-vision@0.10.14/wasm"
    );

    faceLandmarker = await FaceLandmarker.createFromOptions(vision, {
      baseOptions: {
        modelAssetPath:
          "https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/1/face_landmarker.task",
        delegate: "GPU",
      },
      outputFaceBlendshapes: false,
      outputFacialTransformationMatrixes: true,
      runningMode: "VIDEO",
      numFaces: 1,
    });

    loadingStatus.textContent = "Opening camera...";
    loadingBarFill.style.width = "80%";

    const stream = await navigator.mediaDevices.getUserMedia({
      video: { facingMode: "user", width: { ideal: 1280 }, height: { ideal: 720 } },
      audio: false,
    });
    video.srcObject = stream;
    await video.play();

    canvas.width = video.videoWidth || 1280;
    canvas.height = video.videoHeight || 720;

    loadingBarFill.style.width = "100%";
    loadingStatus.textContent = "Ready";

    setTimeout(() => {
      loadingScreen.classList.add("fade-out");
      appEl.classList.remove("hidden");
      initMap(13.0827, 80.2707);
      if (map) map.invalidateSize();
      logEvent("WakeMate screening started");
      requestAnimationFrame(processFrame);
    }, 350);
  } catch (err) {
    loadingStatus.textContent = `Error: ${err.message}`;
    logEvent(`Init error: ${err.message}`);
  }
}

const LEFT_EYE = [33, 160, 158, 133, 153, 144];
const RIGHT_EYE = [362, 385, 387, 263, 373, 380];

function processFrame() {
  const now = performance.now();
  ctx.clearRect(0, 0, canvas.width, canvas.height);

  if (video.readyState >= 2 && faceLandmarker) {
    const result = faceLandmarker.detectForVideo(video, now);

    if (!result.faceLandmarks || result.faceLandmarks.length === 0) {
      // Eyes covered or face not visible -> CAMERA_OFF
      if (!noFaceStart) noFaceStart = now;
      if (now - noFaceStart >= NO_FACE_CAMERA_OFF_MS && currentState !== "ALARM") {
        sendArduinoState("CAMERA_OFF");
      }
      earValEl.textContent = "--";
      marValEl.textContent = "--";
    } else {
      noFaceStart = null;
      const lm = result.faceLandmarks[0];

      // Draw subtle eye & mouth landmarks
      ctx.fillStyle = "#22c55e";
      for (const idx of [...LEFT_EYE, ...RIGHT_EYE, 13, 14, 78, 308]) {
        const pt = lm[idx];
        ctx.beginPath();
        ctx.arc(pt.x * canvas.width, pt.y * canvas.height, 2.2, 0, Math.PI * 2);
        ctx.fill();
      }

      const leftEAR = computeEyeEAR(lm, LEFT_EYE);
      const rightEAR = computeEyeEAR(lm, RIGHT_EYE);
      const ear = (leftEAR + rightEAR) / 2;
      const mar = computeMAR(lm);

      let yaw = 0, pitch = 0, roll = 0;
      if (result.facialTransformationMatrixes?.length > 0) {
        ({ yaw, pitch, roll } = extractHeadPoseDeg(
          result.facialTransformationMatrixes[0].data
        ));
      }

      earValEl.textContent = ear.toFixed(2);
      marValEl.textContent = mar.toFixed(2);
      yawValEl.textContent = `${yaw.toFixed(1)}°`;
      pitchValEl.textContent = `${pitch.toFixed(1)}°`;
      rollValEl.textContent = `${roll.toFixed(1)}°`;

      // Check EAR (prolonged eye closure 1.5s -> warning, 5.0s -> immediate ALARM)
      if (ear < EAR_THRESHOLD) {
        if (!earBelowStart) earBelowStart = now;
        const closedMs = now - earBelowStart;
        if (closedMs >= EYES_CLOSED_ALARM_MS && currentState !== "ALARM") {
          warningCount = MAX_WARNINGS;
          warningCountEl.textContent = `${warningCount} / ${MAX_WARNINGS}`;
          ackBtn.disabled = false;
          sendArduinoState("ALARM");
        } else if (closedMs >= EAR_PROLONGED_MS) {
          triggerWarning(`Prolonged eye closure (EAR ${ear.toFixed(2)})`);
        }
      } else {
        earBelowStart = null;
      }

      // Check MAR (yawn)
      if (mar > MAR_THRESHOLD) {
        if (!marAboveStart) marAboveStart = now;
        if (now - marAboveStart >= MAR_DURATION_MS) {
          triggerWarning(`Yawn detected (MAR ${mar.toFixed(2)})`);
        }
      } else {
        marAboveStart = null;
      }

      // Check Head Pose
      const poseExceeded =
        Math.abs(yaw) > YAW_MAX_DEG ||
        Math.abs(pitch) > PITCH_MAX_DEG ||
        Math.abs(roll) > ROLL_MAX_DEG;

      if (poseExceeded) {
        if (!poseExceedStart) poseExceedStart = now;
        if (now - poseExceedStart >= 1000) {
          triggerWarning(
            `Head tilt (Y:${yaw.toFixed(0)}° P:${pitch.toFixed(0)}° R:${roll.toFixed(0)}°)`
          );
        }
      } else {
        poseExceedStart = null;
      }

      // Recover from CAMERA_OFF back to NORMAL if not in ALARM
      if (currentState === "CAMERA_OFF") {
        sendArduinoState("NORMAL");
      }
    }
  }

  requestAnimationFrame(processFrame);
}

init();

// --- Live GPS, Leaflet Map & Nearest Parkable Area ---
const SOS_NUMBER = "+917418901630";
let map = null;
let driverMarker = null;
let parkingLayer = null;
let routeLine = null;
let nearestSpot = null;
let currentCoords = null;
let lastParkingFetchCoords = null;

function haversineMeters(lat1, lon1, lat2, lon2) {
  const R = 6371000;
  const toRad = (d) => (d * Math.PI) / 180;
  const dLat = toRad(lat2 - lat1);
  const dLon = toRad(lon2 - lon1);
  const a =
    Math.sin(dLat / 2) ** 2 +
    Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLon / 2) ** 2;
  return 2 * R * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

function initMap(lat, lng) {
  if (map || typeof L === "undefined") return;
  map = L.map("map").setView([lat, lng], 15);
  L.tileLayer("https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png", {
    attribution: "&copy; OpenStreetMap",
    maxZoom: 19,
  }).addTo(map);
  parkingLayer = L.layerGroup().addTo(map);
}

async function queryOverpassSpots(lat, lng, radiusM) {
  const query = `[out:json][timeout:10];(node["highway"="rest_area"](around:${radiusM},${lat},${lng});node["highway"="services"](around:${radiusM},${lat},${lng});node["highway"="layby"](around:${radiusM},${lat},${lng});node["amenity"="fuel"](around:${radiusM},${lat},${lng});node["amenity"="parking"](around:${radiusM},${lat},${lng});way["amenity"="parking"](around:${radiusM},${lat},${lng});way["leisure"="park"](around:${radiusM},${lat},${lng}););out center 25;`;
  const endpoints = [
    `https://overpass-api.de/api/interpreter?data=${encodeURIComponent(query)}`,
    `https://overpass.kumi.systems/api/interpreter?data=${encodeURIComponent(query)}`,
  ];
  for (const url of endpoints) {
    try {
      const res = await fetch(url);
      if (res.ok) return await res.json();
    } catch {
      // Try next mirror
    }
  }

  // Fallback to Nominatim if Overpass mirrors are rate-limited/unavailable
  try {
    const delta = radiusM / 111000;
    const viewbox = `${lng - delta},${lat + delta},${lng + delta},${lat - delta}`;
    const nomUrl = `https://nominatim.openstreetmap.org/search?format=json&q=parking&bounded=1&viewbox=${viewbox}&limit=15`;
    const res = await fetch(nomUrl);
    if (res.ok) {
      const items = await res.json();
      return {
        elements: items.map((it) => ({
          lat: parseFloat(it.lat),
          lon: parseFloat(it.lon),
          tags: { name: it.display_name?.split(",")[0] || "Safe Parking", amenity: "parking" },
        })),
      };
    }
  } catch {
    // Ignore
  }
  return null;
}

async function findNearestParking(lat, lng) {
  if (
    lastParkingFetchCoords &&
    haversineMeters(lat, lng, lastParkingFetchCoords.lat, lastParkingFetchCoords.lng) < 150
  ) {
    return;
  }
  lastParkingFetchCoords = { lat, lng };

  let usedRadius = 1000;
  let data = await queryOverpassSpots(lat, lng, 1000);
  if (data && (!data.elements || data.elements.length === 0)) {
    usedRadius = 3000;
    data = await queryOverpassSpots(lat, lng, 3000);
  }

  try {
    if (!data) {
      throw new Error("Overpass mirrors unavailable");
    }
    if (!parkingLayer) return;
    parkingLayer.clearLayers();

    const spots = (data.elements || [])
      .map((el) => {
        const pLat = el.lat ?? el.center?.lat;
        const pLng = el.lon ?? el.center?.lon;
        if (pLat == null || pLng == null) return null;
        const isFuel = el.tags?.amenity === "fuel";
        const kind = isFuel ? "Fuel / Pull-over" : "Safe Parking / Rest";
        return {
          lat: pLat,
          lng: pLng,
          kind,
          name: el.tags?.name || kind,
          dist: haversineMeters(lat, lng, pLat, pLng),
        };
      })
      .filter(Boolean)
      .sort((a, b) => a.dist - b.dist);

    if (spots.length === 0) {
      nearestSpot = null;
      if (routeLine && map) {
        map.removeLayer(routeLine);
        routeLine = null;
      }
      gpsStatusEl.textContent = `GPS: ${lat.toFixed(5)}, ${lng.toFixed(5)} — No pull-over spots within 1 km`;
      navParkingLink.classList.add("hidden");
      return;
    }

    const nearSpot = spots[0];
    const medSpot = spots[1] || spots[0];
    const farSpot = spots[spots.length - 1] || spots[0];
    const tiered = [
      { spot: nearSpot, tier: "Near", color: "#22c55e" },
      { spot: medSpot, tier: "Medium", color: "#f59e0b" },
      { spot: farSpot, tier: "1 km", color: "#3b82f6" },
    ];

    nearestSpot = nearSpot;
    const tierBtns = [tierNearBtn, tierMedBtn, tierFarBtn];
    tierBtns.forEach((b) => b.classList.add("hidden"));

    tiered.forEach(({ spot, tier, color }, idx) => {
      const marker = L.circleMarker([spot.lat, spot.lng], {
        radius: idx === 0 ? 9 : 7,
        color,
        fillColor: color,
        fillOpacity: 0.85,
      }).addTo(parkingLayer);
      marker.bindPopup(`<b>[${tier}] ${spot.name}</b><br>${Math.round(spot.dist)} m away`);
      if (idx === 0) marker.openPopup();

      const btn = tierBtns[idx];
      if (btn) {
        btn.textContent = `${tier} (${Math.round(spot.dist)}m)`;
        btn.classList.remove("hidden");
        btn.onclick = () => {
          nearestSpot = spot;
          marker.openPopup();
          if (currentCoords) updateRealtimeRoute(currentCoords.lat, currentCoords.lng);
          navParkingLink.href = `https://www.google.com/maps/dir/?api=1&destination=${spot.lat},${spot.lng}`;
        };
      }
    });

    updateRealtimeRoute(lat, lng);
    navParkingLink.href = `https://www.google.com/maps/dir/?api=1&destination=${nearestSpot.lat},${nearestSpot.lng}`;
    navParkingLink.classList.remove("hidden");
  } catch (err) {
    logEvent(`Parking lookup error: ${err.message}`);
  }
}

async function updateRealtimeRoute(lat, lng) {
  if (!map || !nearestSpot) return;
  const straightDistM = Math.round(
    haversineMeters(lat, lng, nearestSpot.lat, nearestSpot.lng)
  );

  try {
    const url = `https://router.project-osrm.org/route/v1/driving/${lng},${lat};${nearestSpot.lng},${nearestSpot.lat}?overview=full&geometries=geojson&steps=true`;
    const res = await fetch(url);
    const data = await res.json();
    const route = data.routes?.[0];
    if (route?.geometry?.coordinates?.length) {
      const latLngs = route.geometry.coordinates.map(([cLng, cLat]) => [cLat, cLng]);
      if (!routeLine) {
        routeLine = L.polyline(latLngs, {
          color: "#3b82f6",
          weight: 5,
          opacity: 0.9,
        }).addTo(map);
      } else {
        routeLine.setLatLngs(latLngs);
      }
      const roadDistM = Math.round(route.distance);
      const etaMin = Math.max(1, Math.round(route.duration / 60));
      const firstStep = route.legs?.[0]?.steps?.[0];
      const turnText = firstStep?.maneuver?.instruction
        ? ` · ${firstStep.maneuver.instruction}`
        : "";
      gpsStatusEl.textContent = `Route to ${nearestSpot.name}: ${roadDistM} m (~${etaMin} min)${turnText}`;
      return;
    }
  } catch {
    // Fallback to straight line if OSRM is unavailable
  }

  gpsStatusEl.textContent = `Nearest: ${nearestSpot.name} (${straightDistM} m away)`;
  const coords = [
    [lat, lng],
    [nearestSpot.lat, nearestSpot.lng],
  ];
  if (!routeLine) {
    routeLine = L.polyline(coords, {
      color: "#22c55e",
      weight: 4,
      dashArray: "8, 6",
    }).addTo(map);
  } else {
    routeLine.setLatLngs(coords);
  }
}

relocateBtn.addEventListener("click", () => {
  if (currentCoords && map) {
    map.setView([currentCoords.lat, currentCoords.lng], 15);
    lastParkingFetchCoords = null;
    findNearestParking(currentCoords.lat, currentCoords.lng);
  } else if ("geolocation" in navigator) {
    gpsStatusEl.textContent = "Relocating GPS...";
    navigator.geolocation.getCurrentPosition((pos) => {
      const { latitude: lat, longitude: lng } = pos.coords;
      currentCoords = { lat, lng };
      initMap(lat, lng);
      map.setView([lat, lng], 15);
      lastParkingFetchCoords = null;
      findNearestParking(lat, lng);
    });
  }
});

if ("geolocation" in navigator) {
  const onPos = (pos) => {
    const { latitude: lat, longitude: lng } = pos.coords;
    currentCoords = { lat, lng };
    initMap(lat, lng);

    if (map) {
      if (!driverMarker) {
        driverMarker = L.marker([lat, lng]).addTo(map).bindPopup("Your Location");
        map.setView([lat, lng], 15);
      } else {
        driverMarker.setLatLng([lat, lng]);
      }
    }
    updateRealtimeRoute(lat, lng);
    findNearestParking(lat, lng);
  };

  // Fast initial fix (Wi-Fi/network) so it doesn't hang on "Locating GPS..."
  navigator.geolocation.getCurrentPosition(
    onPos,
    (err) => {
      gpsStatusEl.textContent = `GPS unavailable (${err.message}) — using default location`;
      initMap(13.0827, 80.2707);
      if (map) map.invalidateSize();
      findNearestParking(13.0827, 80.2707);
    },
    { enableHighAccuracy: false, maximumAge: 60000, timeout: 4000 }
  );

  // Continuous live tracking
  navigator.geolocation.watchPosition(
    onPos,
    () => {},
    { enableHighAccuracy: true, maximumAge: 5000, timeout: 10000 }
  );
} else {
  gpsStatusEl.textContent = "Geolocation not supported in this browser.";
}

// --- One-Click SOS Button (WhatsApp primary, SMS fallback when offline) ---
sosBtn.addEventListener("click", () => {
  const locText = currentCoords
    ? `https://maps.google.com/?q=${currentCoords.lat},${currentCoords.lng}`
    : "Location unavailable";
  const message = `SOS! WakeMate Drowsiness/Emergency Alert. State: ${currentState}. Driver location: ${locText}`;
  const encoded = encodeURIComponent(message);

  if (navigator.onLine) {
    logEvent(`SOS WhatsApp -> ${SOS_NUMBER}`);
    window.open(`https://wa.me/917418901630?text=${encoded}`, "_blank", "noopener");
  } else {
    logEvent(`Offline: SOS SMS fallback -> ${SOS_NUMBER}`);
    window.location.href = `sms:+917418901630?body=${encoded}`;
  }
});

// --- Mate-Eyes Model Integration (optional local sidecar on :8090) ---
async function runMateEyesCheck() {
  if (video.readyState < 2) return;
  try {
    const snap = document.createElement("canvas");
    snap.width = 320;
    snap.height = 180;
    snap.getContext("2d").drawImage(video, 0, 0, snap.width, snap.height);
    const dataUrl = snap.toDataURL("image/jpeg", 0.7);

    const res = await fetch("http://127.0.0.1:8090/mate-eyes/analyze", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ image: dataUrl }),
    });
    if (!res.ok) return;
    const data = await res.json();
    if (data.driver_state === "eyes_covered" || data.eyes_visible === "no") {
      sendArduinoState("CAMERA_OFF");
    } else if (data.driver_state === "drowsy" || data.driver_state === "yawning") {
      triggerWarning(`Mate-Eyes: ${data.driver_state}`);
    }
  } catch {
    // Mate-Eyes sidecar not running; ignore silently
  }
}
setInterval(runMateEyesCheck, 4000);
