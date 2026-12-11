import { FilesetResolver, FaceLandmarker, type NormalizedLandmark } from '@mediapipe/tasks-vision';
import type { FaceMetrics, Point2D, TestOverrideMode } from '../types';

// Standard 468-landmark MediaPipe FaceMesh indices
const LEFT_EYE_EAR_IDX = [33, 160, 158, 133, 153, 144];
const RIGHT_EYE_EAR_IDX = [362, 385, 387, 263, 373, 380];

// Contour indices for clean automotive overlay rendering
const LEFT_EYE_CONTOUR = [33, 7, 163, 144, 145, 153, 154, 155, 133, 173, 157, 158, 159, 160, 161, 246];
const RIGHT_EYE_CONTOUR = [362, 382, 381, 380, 374, 373, 390, 249, 263, 466, 388, 387, 386, 385, 384, 398];
const MOUTH_INNER_CONTOUR = [78, 191, 80, 81, 82, 13, 312, 311, 310, 415, 308, 324, 318, 402, 317, 14, 87, 178, 88, 95];
const FACE_OVAL_KEY = [10, 338, 297, 332, 284, 251, 389, 356, 454, 323, 361, 288, 397, 365, 379, 378, 400, 377, 152, 148, 176, 149, 150, 136, 172, 58, 132, 93, 234, 127, 162, 21, 54, 103, 67, 109];

function dist2D(a: NormalizedLandmark, b: NormalizedLandmark): number {
  const dx = a.x - b.x;
  const dy = a.y - b.y;
  return Math.hypot(dx, dy);
}

function computeEyeAspectRatio(landmarks: NormalizedLandmark[], indices: number[]): number {
  const [p0, p1, p2, p3, p4, p5] = indices.map((i) => landmarks[i]);
  if (!p0 || !p1 || !p2 || !p3 || !p4 || !p5) return 0.3;
  const vertical1 = dist2D(p1, p5);
  const vertical2 = dist2D(p2, p4);
  const horizontal = dist2D(p0, p3);
  if (horizontal < 1e-5) return 0.3;
  return (vertical1 + vertical2) / (2.0 * horizontal);
}

function computeMouthAspectRatio(landmarks: NormalizedLandmark[]): number {
  const left = landmarks[78];
  const right = landmarks[308];
  const top1 = landmarks[82];
  const bot1 = landmarks[87];
  const top2 = landmarks[13];
  const bot2 = landmarks[14];
  const top3 = landmarks[312];
  const bot3 = landmarks[317];
  if (!left || !right || !top1 || !bot1 || !top2 || !bot2 || !top3 || !bot3) return 0.08;
  const horiz = dist2D(left, right);
  if (horiz < 1e-5) return 0.08;
  const vert = (dist2D(top1, bot1) + dist2D(top2, bot2) + dist2D(top3, bot3)) / 3.0;
  return vert / horiz;
}

/**
 * Extracts Yaw, Pitch, Roll (degrees) from MediaPipe 4x4 facial transformation matrix
 * (column-major or row-major rotation submatrix) with geometric fallback if matrix absent.
 */
function extractHeadPoseDegrees(
  matrixData: number[] | Float32Array | undefined,
  landmarks: NormalizedLandmark[]
): { yaw: number; pitch: number; roll: number } {
  if (matrixData && matrixData.length === 16) {
    // MediaPipe Tasks Vision outputs row-major 4x4 transformation matrix
    const r00 = matrixData[0];
    const r01 = matrixData[1];
    const r02 = matrixData[2];
    const r10 = matrixData[4];
    const r11 = matrixData[5];
    const r12 = matrixData[6];
    const r20 = matrixData[8];
    const r21 = matrixData[9];
    const r22 = matrixData[10];

    const sy = Math.sqrt(r00 * r00 + r10 * r10);
    const singular = sy < 1e-6;

    let pitchRad: number;
    let yawRad: number;
    let rollRad: number;

    if (!singular) {
      pitchRad = Math.atan2(r21, r22);
      yawRad = Math.atan2(-r20, sy);
      rollRad = Math.atan2(r10, r00);
    } else {
      pitchRad = Math.atan2(-r12, r11);
      yawRad = Math.atan2(-r20, sy);
      rollRad = 0;
    }

    const radToDeg = 180 / Math.PI;
    // Clamp minor optical noise and normalize to driver-facing sign conventions
    const clamp = (v: number) => Math.max(-65, Math.min(65, v));
    return {
      yaw: clamp(yawRad * radToDeg),
      pitch: clamp(pitchRad * radToDeg),
      roll: clamp(rollRad * radToDeg),
    };
  }

  // Geometric fallback from eyes + nose landmarks
  const leftEye = landmarks[33];
  const rightEye = landmarks[263];
  const nose = landmarks[1];
  const chin = landmarks[152];
  const forehead = landmarks[10];
  if (!leftEye || !rightEye || !nose || !chin || !forehead) {
    return { yaw: 0, pitch: 0, roll: 0 };
  }

  const eyeMidX = (leftEye.x + rightEye.x) / 2;
  const eyeMidY = (leftEye.y + rightEye.y) / 2;
  const eyeSpan = Math.max(0.05, Math.abs(rightEye.x - leftEye.x));
  const faceHeight = Math.max(0.08, Math.abs(chin.y - forehead.y));

  const yaw = ((nose.x - eyeMidX) / eyeSpan) * 70;
  const pitch = (((nose.y - eyeMidY) / faceHeight) - 0.24) * 95;
  const roll = Math.atan2(rightEye.y - leftEye.y, rightEye.x - leftEye.x) * (180 / Math.PI);

  return { yaw, pitch, roll };
}

function mapPoints(landmarks: NormalizedLandmark[], indices: number[]): Point2D[] {
  return indices
    .map((idx) => landmarks[idx])
    .filter(Boolean)
    .map((pt) => ({ x: pt.x, y: pt.y }));
}

export interface HeadPoseCalibration {
  yawOffset: number;
  pitchOffset: number;
  rollOffset: number;
}

export class WakeMateVisionEngine {
  private landmarker: FaceLandmarker | null = null;
  private initPromise: Promise<boolean> | null = null;
  private isReady = false;
  private lastVideoTime = -1;
  private frameCounter = 0;
  private fpsWindowStart = performance.now();
  private currentFps = 0;
  private smoothedEar = 0.30;
  private smoothedMar = 0.08;
  private smoothedYaw = 0;
  private smoothedPitch = 0;
  private smoothedRoll = 0;
  private calibration: HeadPoseCalibration = { yawOffset: 0, pitchOffset: 0, rollOffset: 0 };

  async initialize(): Promise<boolean> {
    if (this.isReady && this.landmarker) return true;
    if (this.initPromise) return this.initPromise;

    this.initPromise = (async () => {
      try {
        const vision = await FilesetResolver.forVisionTasks(
          'https://cdn.jsdelivr.net/npm/@mediapipe/tasks-vision@0.10.18/wasm'
        );

        try {
          this.landmarker = await FaceLandmarker.createFromOptions(vision, {
            baseOptions: {
              modelAssetPath:
                'https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/1/face_landmarker.task',
              delegate: 'GPU',
            },
            runningMode: 'VIDEO',
            numFaces: 1,
            minFaceDetectionConfidence: 0.45,
            minFacePresenceConfidence: 0.45,
            minTrackingConfidence: 0.45,
            outputFacialTransformationMatrixes: true,
            outputFaceBlendshapes: false,
          });
        } catch {
          // Fallback to CPU delegate if WebGL/GPU delegate fails on restricted devices
          this.landmarker = await FaceLandmarker.createFromOptions(vision, {
            baseOptions: {
              modelAssetPath:
                'https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/1/face_landmarker.task',
              delegate: 'CPU',
            },
            runningMode: 'VIDEO',
            numFaces: 1,
            minFaceDetectionConfidence: 0.45,
            minFacePresenceConfidence: 0.45,
            minTrackingConfidence: 0.45,
            outputFacialTransformationMatrixes: true,
            outputFaceBlendshapes: false,
          });
        }

        this.isReady = true;
        return true;
      } catch (err) {
        console.warn('[WakeMateVisionEngine] MediaPipe initialization fallback:', err);
        this.isReady = false;
        return false;
      }
    })();

    return this.initPromise;
  }

  getReady(): boolean {
    return this.isReady;
  }

  calibrateCurrentPose(): void {
    this.calibration = {
      yawOffset: this.smoothedYaw + this.calibration.yawOffset,
      pitchOffset: this.smoothedPitch + this.calibration.pitchOffset,
      rollOffset: this.smoothedRoll + this.calibration.rollOffset,
    };
  }

  resetCalibration(): void {
    this.calibration = { yawOffset: 0, pitchOffset: 0, rollOffset: 0 };
  }

  private tickFps(now: number): number {
    this.frameCounter += 1;
    const elapsed = now - this.fpsWindowStart;
    if (elapsed >= 750) {
      this.currentFps = Math.round((this.frameCounter * 1000) / elapsed);
      this.frameCounter = 0;
      this.fpsWindowStart = now;
    }
    return this.currentFps;
  }

  /**
   * Produces real MediaPipe 468-landmark telemetry when camera & model are active,
   * or deterministic synthetic sensor readings when a calibration test override is engaged.
   */
  processFrame(video: HTMLVideoElement | null, testOverride: TestOverrideMode): FaceMetrics {
    const now = performance.now();
    const fps = this.tickFps(now);

    if (testOverride !== 'none') {
      return this.generateTestOverrideMetrics(testOverride, now, fps || 28);
    }

    if (
      !this.landmarker ||
      !video ||
      video.readyState < 2 ||
      video.videoWidth === 0 ||
      video.videoHeight === 0
    ) {
      return {
        faceDetected: false,
        ear: 0,
        mar: 0,
        yaw: 0,
        pitch: 0,
        roll: 0,
        fps,
        leftEyePoints: [],
        rightEyePoints: [],
        mouthPoints: [],
        faceOvalPoints: [],
        timestamp: now,
      };
    }

    if (video.currentTime === this.lastVideoTime) {
      return {
        faceDetected: true,
        ear: this.smoothedEar,
        mar: this.smoothedMar,
        yaw: this.smoothedYaw,
        pitch: this.smoothedPitch,
        roll: this.smoothedRoll,
        fps,
        leftEyePoints: [],
        rightEyePoints: [],
        mouthPoints: [],
        faceOvalPoints: [],
        timestamp: now,
      };
    }
    this.lastVideoTime = video.currentTime;

    try {
      const result = this.landmarker.detectForVideo(video, now);
      const landmarks = result.faceLandmarks?.[0];

      if (!landmarks || landmarks.length < 400) {
        return {
          faceDetected: false,
          ear: 0,
          mar: 0,
          yaw: 0,
          pitch: 0,
          roll: 0,
          fps,
          leftEyePoints: [],
          rightEyePoints: [],
          mouthPoints: [],
          faceOvalPoints: [],
          timestamp: now,
        };
      }

      const leftEar = computeEyeAspectRatio(landmarks, LEFT_EYE_EAR_IDX);
      const rightEar = computeEyeAspectRatio(landmarks, RIGHT_EYE_EAR_IDX);
      const rawEar = (leftEar + rightEar) / 2;
      const rawMar = computeMouthAspectRatio(landmarks);
      const matrixData = result.facialTransformationMatrixes?.[0]?.data;
      const rawPose = extractHeadPoseDegrees(matrixData, landmarks);

      const alpha = 0.38;
      this.smoothedEar = this.smoothedEar * (1 - alpha) + rawEar * alpha;
      this.smoothedMar = this.smoothedMar * (1 - alpha) + rawMar * alpha;
      this.smoothedYaw = this.smoothedYaw * (1 - alpha) + (rawPose.yaw - this.calibration.yawOffset) * alpha;
      this.smoothedPitch = this.smoothedPitch * (1 - alpha) + (rawPose.pitch - this.calibration.pitchOffset) * alpha;
      this.smoothedRoll = this.smoothedRoll * (1 - alpha) + (rawPose.roll - this.calibration.rollOffset) * alpha;

      return {
        faceDetected: true,
        ear: this.smoothedEar,
        mar: this.smoothedMar,
        yaw: this.smoothedYaw,
        pitch: this.smoothedPitch,
        roll: this.smoothedRoll,
        fps,
        leftEyePoints: mapPoints(landmarks, LEFT_EYE_CONTOUR),
        rightEyePoints: mapPoints(landmarks, RIGHT_EYE_CONTOUR),
        mouthPoints: mapPoints(landmarks, MOUTH_INNER_CONTOUR),
        faceOvalPoints: mapPoints(landmarks, FACE_OVAL_KEY),
        timestamp: now,
      };
    } catch {
      return {
        faceDetected: false,
        ear: 0,
        mar: 0,
        yaw: 0,
        pitch: 0,
        roll: 0,
        fps,
        leftEyePoints: [],
        rightEyePoints: [],
        mouthPoints: [],
        faceOvalPoints: [],
        timestamp: now,
      };
    }
  }

  /**
   * Generates clean synthetic landmarks for bench-testing EAR, MAR, Head Tilt, and Camera-Off
   * state machine thresholds when evaluating without a physical webcam or during sensor drills.
   */
  private generateTestOverrideMetrics(mode: TestOverrideMode, now: number, fps: number): FaceMetrics {
    if (mode === 'camera_off') {
      return {
        faceDetected: false,
        ear: 0,
        mar: 0,
        yaw: 0,
        pitch: 0,
        roll: 0,
        fps,
        leftEyePoints: [],
        rightEyePoints: [],
        mouthPoints: [],
        faceOvalPoints: [],
        timestamp: now,
      };
    }

    const jitter = Math.sin(now / 180) * 0.008;
    const eyeOpenY = mode === 'drowsy_eyes' ? 0.006 : 0.022;
    const mouthOpenY = mode === 'yawn' ? 0.056 : 0.012;
    const tiltShiftX = mode === 'head_tilt' ? 0.045 : 0;
    const tiltShiftY = mode === 'head_tilt' ? 0.032 : 0;

    const makeEllipse = (cx: number, cy: number, rx: number, ry: number, steps = 12): Point2D[] =>
      Array.from({ length: steps }, (_, i) => {
        const theta = (i / steps) * Math.PI * 2;
        return {
          x: cx + Math.cos(theta) * rx,
          y: cy + Math.sin(theta) * ry,
        };
      });

    return {
      faceDetected: true,
      ear: mode === 'drowsy_eyes' ? 0.13 + jitter : 0.29 + jitter,
      mar: mode === 'yawn' ? 0.36 + jitter : 0.09 + Math.abs(jitter),
      yaw: mode === 'head_tilt' ? 24.5 + Math.sin(now / 300) * 1.2 : 1.4 + Math.sin(now / 700) * 1.1,
      pitch: mode === 'head_tilt' ? 18.2 + Math.cos(now / 300) * 0.8 : -0.8 + Math.cos(now / 800) * 0.9,
      roll: mode === 'head_tilt' ? 16.8 : 0.6,
      fps,
      leftEyePoints: makeEllipse(0.41 + tiltShiftX, 0.43 + tiltShiftY, 0.045, eyeOpenY, 12),
      rightEyePoints: makeEllipse(0.59 + tiltShiftX, 0.43 + tiltShiftY, 0.045, eyeOpenY, 12),
      mouthPoints: makeEllipse(0.50 + tiltShiftX, 0.63 + tiltShiftY, 0.068, mouthOpenY, 14),
      faceOvalPoints: makeEllipse(0.50 + tiltShiftX, 0.50 + tiltShiftY, 0.21, 0.30, 24),
      timestamp: now,
    };
  }

  dispose(): void {
    this.landmarker?.close();
    this.landmarker = null;
    this.isReady = false;
    this.initPromise = null;
  }
}
