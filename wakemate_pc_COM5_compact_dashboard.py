import cv2
import mediapipe as mp
import numpy as np
import time
import serial
from serial.tools import list_ports
from collections import deque

# ============================================================
# WAKE MATE - LAPTOP DETECTION + ARDUINO ALERT INTEGRATION
# Webcam -> Python/OpenCV/MediaPipe -> USB Serial -> Arduino Uno
# ============================================================

# ---------- USER SETTINGS ----------
CAMERA_INDEX = 1                 # External webcam
SERIAL_PORT = "COM5"             # Change this to your Arduino COM port
SERIAL_BAUD = 9600

EAR_THRESHOLD = 0.20
PROLONGED_CLOSURE_SECONDS = 1.5
PERCLOS_WINDOW_SECONDS = 60.0
PERCLOS_DROWSY_THRESHOLD = 25.0
PERCLOS_SUSTAIN_SECONDS = 10.0
PERCLOS_RECOVERY_THRESHOLD = 20.0
PERCLOS_RECOVERY_SECONDS = 5.0

MAR_THRESHOLD = 0.25
YAWN_SECONDS = 0.8
CAMERA_LOST_SECONDS = 2.0
SMOOTHING_FRAMES = 5

# Three prolonged closure episodes within the rolling 60-second window.
CLOSURES_FOR_WARNING = 3
DROWSY_EVENTS_FOR_LATCH = 3
EYES_CLOSED_ALARM_SECONDS = 5.0

MODEL_PATH = "face_landmarker.task"

# ---------- DISPLAY COLOURS (BGR) ----------
BLUE = (255, 100, 0)
RED = (0, 0, 255)
ORANGE = (0, 165, 255)
WHITE = (255, 255, 255)
CYAN = (255, 255, 0)
GREEN = (0, 255, 0)

RIGHT_EYE = [33, 160, 158, 133, 153, 144]
LEFT_EYE = [362, 385, 387, 263, 373, 380]
MOUTH_POINTS = [13, 14, 82, 87, 312, 317, 78, 308]
HEAD_LANDMARK_IDS = [1, 152, 33, 263, 61, 291]

MODEL_POINTS = np.array([
    (0.0, 0.0, 0.0),
    (0.0, -330.0, -65.0),
    (-225.0, 170.0, -135.0),
    (225.0, 170.0, -135.0),
    (-150.0, -150.0, -125.0),
    (150.0, -150.0, -125.0)
], dtype=np.float64)


def distance(p1, p2):
    return float(np.linalg.norm(np.asarray(p1) - np.asarray(p2)))


def calculate_ear(landmarks, indices):
    points = [(landmarks[i].x, landmarks[i].y) for i in indices]
    horizontal = distance(points[0], points[3])
    if horizontal <= 1e-8:
        return 0.0
    return (distance(points[1], points[5]) + distance(points[2], points[4])) / (2.0 * horizontal)


def calculate_mar(landmarks):
    verticals = [
        distance((landmarks[13].x, landmarks[13].y), (landmarks[14].x, landmarks[14].y)),
        distance((landmarks[82].x, landmarks[82].y), (landmarks[87].x, landmarks[87].y)),
        distance((landmarks[312].x, landmarks[312].y), (landmarks[317].x, landmarks[317].y))
    ]
    horizontal = distance(
        (landmarks[78].x, landmarks[78].y),
        (landmarks[308].x, landmarks[308].y)
    )
    if horizontal <= 1e-8:
        return 0.0
    return sum(verticals) / (3.0 * horizontal)



def draw_dashboard(frame, blink_count, prolonged_count, drowsy_count,
                   yawn_count, perclos):
    """Draw a compact dashboard at the top-left of the full-screen camera feed."""
    frame_h, frame_w = frame.shape[:2]

    # Scale gently with camera resolution so the panel stays compact and readable.
    scale = max(0.75, min(1.0, frame_w / 1280.0))
    margin = int(14 * scale)
    panel_x, panel_y = margin, margin
    panel_w, panel_h = int(315 * scale), int(184 * scale)

    overlay = frame.copy()
    cv2.rectangle(
        overlay,
        (panel_x, panel_y),
        (panel_x + panel_w, panel_y + panel_h),
        (20, 25, 32),
        -1
    )
    cv2.addWeighted(overlay, 0.76, frame, 0.24, 0, frame)

    font = cv2.FONT_HERSHEY_SIMPLEX
    white = (245, 245, 245)
    cyan = (255, 220, 80)

    left = panel_x + int(13 * scale)
    cv2.putText(
        frame, "WAKEMATE",
        (left, panel_y + int(31 * scale)),
        font, 0.72 * scale, cyan, max(1, int(2 * scale)), cv2.LINE_AA
    )
    cv2.line(
        frame,
        (left, panel_y + int(43 * scale)),
        (panel_x + panel_w - int(13 * scale), panel_y + int(43 * scale)),
        white, 1, cv2.LINE_AA
    )

    rows = [
        f"BLINK COUNT       : {blink_count}",
        f"PROLONGED COUNT   : {prolonged_count}",
        f"DROWSINESS COUNT  : {drowsy_count}",
        f"YAWN COUNT        : {yawn_count}",
        f"PERCLOS           : {perclos:.1f}%",
    ]
    y = panel_y + int(68 * scale)
    row_gap = int(22 * scale)
    for label in rows:
        cv2.putText(
            frame, label, (left, y), font, 0.39 * scale,
            white, max(1, int(scale)), cv2.LINE_AA
        )
        y += row_gap


def send_arduino_state(connection, state, previous_state):
    """Send only state changes to reduce serial traffic."""
    if connection is not None and state != previous_state:
        try:
            connection.write((state + "\n").encode("utf-8"))
            connection.flush()
            print("Arduino state:", state)
            return state
        except serial.SerialException as exc:
            print("Serial write failed:", exc)
            return previous_state
    return previous_state


def open_serial():
    try:
        connection = serial.Serial(SERIAL_PORT, SERIAL_BAUD, timeout=0.01)
        time.sleep(2.0)  # Uno resets when serial port opens
        connection.reset_input_buffer()
        print(f"Arduino connected on {SERIAL_PORT}")
        return connection
    except serial.SerialException as exc:
        print(f"Arduino not connected on {SERIAL_PORT}: {exc}")
        print("Detection will run without hardware alerts.")
        return None


# ---------- MEDIAPIPE SETUP ----------
BaseOptions = mp.tasks.BaseOptions
FaceLandmarker = mp.tasks.vision.FaceLandmarker
FaceLandmarkerOptions = mp.tasks.vision.FaceLandmarkerOptions
RunningMode = mp.tasks.vision.RunningMode

options = FaceLandmarkerOptions(
    base_options=BaseOptions(model_asset_path=MODEL_PATH),
    running_mode=RunningMode.VIDEO,
    num_faces=1
)

# ---------- START CAMERA AND SERIAL ----------
camera = cv2.VideoCapture(CAMERA_INDEX)
if not camera.isOpened():
    raise SystemExit(
        f"External webcam could not be opened at index {CAMERA_INDEX}. "
        "Check the webcam connection and camera index."
    )

arduino = open_serial()
arduino_state = None

print("\nWAKE MATE - HARDWARE INTEGRATION TEST")
print("Camera: connected")
print("Press Q in the video window to quit")
print("3 prolonged closures in 60 seconds = intermittent warning")
print("Eyes continuously closed for more than 5 seconds = latched continuous alarm")

# Show the webcam feed across the full display. Press Q to quit.
window_name = "WAKE MATE - External Webcam"
cv2.namedWindow(window_name, cv2.WINDOW_NORMAL)
cv2.setWindowProperty(window_name, cv2.WND_PROP_FULLSCREEN, cv2.WINDOW_FULLSCREEN)

# ---------- DETECTION STATE ----------
ear_history = deque(maxlen=SMOOTHING_FRAMES)
mar_history = deque(maxlen=SMOOTHING_FRAMES)
angle_history = deque(maxlen=SMOOTHING_FRAMES)

perclos_samples = deque()  # (timestamp, duration, closed)
previous_frame_time = None
frame_number = 0

blink_count = 0
yawn_count = 0
prolonged_closure_count = 0
prolonged_closure_times = deque()

eye_closed = False
closure_start = None
prolonged_counted = False

mouth_open = False
yawn_start = None
yawn_counted = False

calibration_frames = 60
calibration_data = []
head_baseline = None

face_missing_start = None
perclos_high_start = None
perclos_recovery_start = None
drowsy_event_count = 0
perclos_event_active = False
alarm_latched = False
reset_wait_for_eyes_open = False

# Use VIDEO timestamps that always increase.
start_monotonic = time.monotonic()
last_timestamp_ms = 0

try:
    with FaceLandmarker.create_from_options(options) as landmarker:
        while True:
            success, frame = camera.read()
            if not success:
                print("Camera frame could not be read.")
                break

            now = time.monotonic()
            height, width = frame.shape[:2]
            if previous_frame_time is None:
                frame_duration = 0.0
            else:
                frame_duration = min(now - previous_frame_time, 0.25)
            previous_frame_time = now

            # MediaPipe VIDEO timestamp in milliseconds.
            timestamp_ms = max(int((now - start_monotonic) * 1000), last_timestamp_ms + 1)
            last_timestamp_ms = timestamp_ms
            rgb = cv2.cvtColor(frame, cv2.COLOR_BGR2RGB)
            mp_image = mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb)
            result = landmarker.detect_for_video(mp_image, timestamp_ms)

            ear_value = None
            mar_value = None
            perclos = 0.0
            eye_status = "NO FACE"
            yawn_status = "NO FACE"
            head_status = "NO FACE"
            pitch_value = None

            face_seen = bool(result.face_landmarks)

            if face_seen:
                face_missing_start = None
                landmarks = result.face_landmarks[0]

                # ----- EYES + SMOOTHING -----
                right_ear = calculate_ear(landmarks, RIGHT_EYE)
                left_ear = calculate_ear(landmarks, LEFT_EYE)
                raw_ear = (right_ear + left_ear) / 2.0
                ear_history.append(raw_ear)
                ear_value = float(np.mean(ear_history))
                eyes_closed_now = ear_value < EAR_THRESHOLD

                if frame_duration > 0:
                    perclos_samples.append((now, frame_duration, eyes_closed_now))

                if eyes_closed_now:
                    if not eye_closed:
                        eye_closed = True
                        closure_start = now
                        prolonged_counted = False

                    closure_duration = now - closure_start

                    if closure_duration >= EYES_CLOSED_ALARM_SECONDS and not reset_wait_for_eyes_open:
                        if not alarm_latched:
                            alarm_latched = True
                            print("CONTINUOUS ALARM: eyes closed for more than 5 seconds.")

                    if closure_duration >= PROLONGED_CLOSURE_SECONDS:
                        eye_status = "PROLONGED CLOSURE"
                        if not prolonged_counted:
                            prolonged_closure_count += 1
                            prolonged_closure_times.append(now)
                            prolonged_counted = True
                            print("Prolonged closure:", prolonged_closure_count)
                    else:
                        eye_status = "EYES CLOSED"
                else:
                    reset_wait_for_eyes_open = False
                    if eye_closed and closure_start is not None:
                        if now - closure_start < PROLONGED_CLOSURE_SECONDS:
                            blink_count += 1
                    eye_closed = False
                    closure_start = None
                    prolonged_counted = False
                    eye_status = "EYES OPEN"

                for idx in RIGHT_EYE + LEFT_EYE:
                    px = int(landmarks[idx].x * width)
                    py = int(landmarks[idx].y * height)
                    cv2.circle(frame, (px, py), 2, BLUE, -1)

                # ----- MOUTH / POSSIBLE YAWN -----
                raw_mar = calculate_mar(landmarks)
                mar_history.append(raw_mar)
                mar_value = float(np.mean(mar_history))

                if mar_value > MAR_THRESHOLD:
                    if not mouth_open:
                        mouth_open = True
                        yawn_start = now
                        yawn_counted = False
                    if now - yawn_start >= YAWN_SECONDS:
                        yawn_status = "POSSIBLE YAWN"
                        if not yawn_counted:
                            yawn_count += 1
                            yawn_counted = True
                    else:
                        yawn_status = "MOUTH OPEN"
                else:
                    mouth_open = False
                    yawn_start = None
                    yawn_counted = False
                    yawn_status = "MOUTH CLOSED"

                for idx in MOUTH_POINTS:
                    px = int(landmarks[idx].x * width)
                    py = int(landmarks[idx].y * height)
                    cv2.circle(frame, (px, py), 2, CYAN, -1)

                # ----- HEAD POSE DISPLAY ONLY -----
                image_points = np.array([
                    (landmarks[idx].x * width, landmarks[idx].y * height)
                    for idx in HEAD_LANDMARK_IDS
                ], dtype=np.float64)
                focal_length = float(width)
                camera_matrix = np.array([
                    [focal_length, 0, width / 2],
                    [0, focal_length, height / 2],
                    [0, 0, 1]
                ], dtype=np.float64)
                distortion = np.zeros((4, 1), dtype=np.float64)
                pnp_ok, rotation_vector, _ = cv2.solvePnP(
                    MODEL_POINTS, image_points, camera_matrix, distortion,
                    flags=cv2.SOLVEPNP_ITERATIVE
                )

                if pnp_ok:
                    rotation_matrix, _ = cv2.Rodrigues(rotation_vector)
                    angles = np.asarray(cv2.RQDecomp3x3(rotation_matrix)[0], dtype=float)
                    angle_history.append(angles)
                    smooth_angles = np.mean(np.asarray(angle_history), axis=0)

                    if head_baseline is None:
                        calibration_data.append(smooth_angles.copy())
                        head_status = f"CALIBRATING {len(calibration_data)}/{calibration_frames}"
                        if len(calibration_data) >= calibration_frames:
                            head_baseline = np.median(np.asarray(calibration_data), axis=0)
                            print("Head-pose reference calibrated.")
                    else:
                        pitch_value = float(smooth_angles[0] - head_baseline[0])
                        yaw_value = float(smooth_angles[1] - head_baseline[1])
                        roll_value = float(smooth_angles[2] - head_baseline[2])
                        head_status = f"P:{pitch_value:.1f} Y:{yaw_value:.1f} R:{roll_value:.1f}"

            else:
                if face_missing_start is None:
                    face_missing_start = now
                eye_status = "NO FACE"
                yawn_status = "NO FACE"
                head_status = "NO FACE"

                # Do not count the loss of face as eye closure.
                eye_closed = False
                closure_start = None
                prolonged_counted = False
                mouth_open = False
                yawn_start = None
                yawn_counted = False
                ear_history.clear()
                mar_history.clear()
                angle_history.clear()

            # ----- PERCLOS: trim and calculate rolling 60s -----
            cutoff = now - PERCLOS_WINDOW_SECONDS
            while perclos_samples and perclos_samples[0][0] < cutoff:
                perclos_samples.popleft()

            valid_time = sum(sample[1] for sample in perclos_samples)
            closed_time = sum(sample[1] for sample in perclos_samples if sample[2])
            if valid_time > 0:
                perclos = 100.0 * closed_time / valid_time

            # ----- REMOVE OLD PROLONGED-CLOSURE EVENTS -----
            while prolonged_closure_times and prolonged_closure_times[0] < cutoff:
                prolonged_closure_times.popleft()

            warning_condition = len(prolonged_closure_times) >= CLOSURES_FOR_WARNING

            # ----- DROWSINESS EVENT: HIGH PERCLOS SUSTAINED -----
            if face_seen and valid_time >= 10.0 and perclos >= PERCLOS_DROWSY_THRESHOLD:
                if perclos_high_start is None:
                    perclos_high_start = now
                if not perclos_event_active and now - perclos_high_start >= PERCLOS_SUSTAIN_SECONDS:
                    drowsy_event_count += 1
                    perclos_event_active = True
                    perclos_recovery_start = None
                    print("Drowsiness event:", drowsy_event_count)
                    if drowsy_event_count >= DROWSY_EVENTS_FOR_LATCH:
                        alarm_latched = True
            else:
                perclos_high_start = None
                if perclos_event_active and perclos <= PERCLOS_RECOVERY_THRESHOLD:
                    if perclos_recovery_start is None:
                        perclos_recovery_start = now
                    elif now - perclos_recovery_start >= PERCLOS_RECOVERY_SECONDS:
                        perclos_event_active = False
                        perclos_recovery_start = None
                elif perclos_event_active:
                    perclos_recovery_start = None

            # ----- RECEIVE PHYSICAL RESET FROM ARDUINO -----
            if arduino is not None:
                try:
                    while arduino.in_waiting:
                        incoming = arduino.readline().decode("utf-8", errors="ignore").strip()
                        if incoming == "RESET":
                            alarm_latched = False
                            drowsy_event_count = 0
                            prolonged_closure_times.clear()
                            prolonged_closure_count = 0
                            warning_condition = False
                            perclos_high_start = None
                            perclos_recovery_start = None
                            perclos_event_active = False

                            # If the eyes are still closed when reset is pressed,
                            # wait until they reopen before allowing the 5-second
                            # continuous-closure alarm to trigger again.
                            reset_wait_for_eyes_open = eye_closed
                            print("Physical reset received. Alert counters reset.")
                except serial.SerialException as exc:
                    print("Serial read failed:", exc)
                    arduino = None

            # ----- SELECT HARDWARE STATE -----
            camera_unavailable = (
                face_missing_start is not None and
                now - face_missing_start >= CAMERA_LOST_SECONDS
            )

            if alarm_latched:
                hardware_state = "ALARM"
            elif warning_condition:
                hardware_state = "WARNING"
            elif camera_unavailable:
                hardware_state = "CAMERA_OFF"
            else:
                hardware_state = "NORMAL"

            arduino_state = send_arduino_state(arduino, hardware_state, arduino_state)

            # ----- DISPLAY: FULL-SCREEN CAMERA + SIX DASHBOARD ITEMS -----
            draw_dashboard(
                frame=frame,
                blink_count=blink_count,
                prolonged_count=prolonged_closure_count,
                drowsy_count=drowsy_event_count,
                yawn_count=yawn_count,
                perclos=perclos
            )
            cv2.imshow("WAKE MATE - External Webcam", frame)
            if cv2.waitKey(1) & 0xFF == ord('q'):
                break

except KeyboardInterrupt:
    print("Stopped by user.")
finally:
    # Put Arduino outputs into safe idle state when Python exits.
    if arduino is not None:
        try:
            arduino.write(b"NORMAL\n")
            arduino.flush()
            arduino.close()
        except serial.SerialException:
            pass
    camera.release()
    cv2.destroyAllWindows()

print("\nWAKE MATE SESSION ENDED")
print("Blinks:", blink_count)
print("Prolonged closures:", prolonged_closure_count)
print("Possible yawns:", yawn_count)
print("Drowsiness events:", drowsy_event_count)
print("Final PERCLOS:", round(perclos, 2), "%")
